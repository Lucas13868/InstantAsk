package io.github.instantask.infrastructure.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ChatMessage;
import io.github.instantask.domain.model.ChatRequest;
import io.github.instantask.domain.model.ImageAttachment;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.model.StreamEvent;
import io.github.instantask.domain.port.AiProvider;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import io.github.instantask.domain.port.StreamHandle;
import io.github.instantask.domain.port.StreamListener;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class OpenAiCompatibleProvider implements AiProvider {

    private static final Logger LOGGER = LoggerFactory.getLogger(OpenAiCompatibleProvider.class);

    private final ProviderEndpointConfig config;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ModelListParser modelListParser;
    private final HttpErrorClassifier errorClassifier;
    private final SseStreamParser sseStreamParser;
    private final ExecutorService streamExecutor;
    private final ScheduledExecutorService timeoutScheduler;

    public OpenAiCompatibleProvider(
            ProviderEndpointConfig config,
            HttpClient httpClient,
            ObjectMapper objectMapper,
            ModelListParser modelListParser,
            ExecutorService streamExecutor,
            ScheduledExecutorService timeoutScheduler) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.modelListParser = Objects.requireNonNull(modelListParser, "modelListParser must not be null");
        this.streamExecutor = Objects.requireNonNull(streamExecutor, "streamExecutor must not be null");
        this.timeoutScheduler = Objects.requireNonNull(timeoutScheduler, "timeoutScheduler must not be null");
        this.errorClassifier = new HttpErrorClassifier(objectMapper);
        this.sseStreamParser = new SseStreamParser(objectMapper, errorClassifier);
    }

    @Override
    public ProviderId id() {
        return config.providerId();
    }

    @Override
    public boolean requiresApiKeyForModelList() {
        return config.requiresApiKeyForModelList();
    }

    @Override
    public CompletableFuture<List<AiModelInfo>> listVisionModels(String apiKey) {
        String normalizedKey = (apiKey == null || apiKey.isBlank()) ? null : apiKey.trim();
        if (config.requiresApiKeyForModelList() && normalizedKey == null) {
            return CompletableFuture.failedFuture(new AiProviderException(
                    ErrorCode.MISSING_API_KEY,
                    0,
                    "API key is required to list models for " + config.providerId().id()));
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(config.resolvePath("models"))
                .timeout(config.catalogTimeout())
                .header("Accept", "application/json")
                .GET();
        applyDefaultHeaders(builder);
        if (normalizedKey != null) {
            builder.header("Authorization", "Bearer " + normalizedKey);
        }

        return httpClient.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, throwable) -> {
                    if (throwable != null) {
                        throw mapTransportException(throwable, normalizedKey);
                    }
                    int status = response.statusCode();
                    if (status < 200 || status >= 300) {
                        throw errorClassifier.classify(status, response.body(), normalizedKey);
                    }
                    return modelListParser.parse(response.body());
                });
    }

    @Override
    public StreamHandle streamChat(ChatRequest request, StreamListener listener) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(listener, "listener must not be null");

        String payloadJson = serializeChatRequest(request);
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(config.resolvePath("chat/completions"))
                .timeout(config.chatResponseHeaderTimeout())
                .header("Authorization", "Bearer " + request.apiKey())
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(payloadJson, StandardCharsets.UTF_8));
        applyDefaultHeaders(builder);

        ActiveStreamHandle handle = new ActiveStreamHandle(listener, request.apiKey());
        CompletableFuture<HttpResponse<InputStream>> responseFuture = httpClient.sendAsync(
                builder.build(),
                HttpResponse.BodyHandlers.ofInputStream());
        handle.attachResponseFuture(responseFuture);

        responseFuture.whenCompleteAsync((response, throwable) -> {
            if (handle.isCancelledOrStopped()) {
                closeQuietly(response != null ? response.body() : null);
                return;
            }
            if (throwable != null) {
                handle.emitTerminal(new StreamEvent.Failed(
                        mapTransportException(throwable, request.apiKey())));
                return;
            }

            InputStream bodyStream = response.body();
            handle.attachBodyStream(bodyStream);
            if (handle.isCancelledOrStopped()) {
                closeQuietly(bodyStream);
                return;
            }

            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                String errorBody = readAllQuietly(bodyStream);
                handle.emitTerminal(new StreamEvent.Failed(
                        errorClassifier.classify(status, errorBody, request.apiKey())));
                return;
            }

            handle.resetIdleWatchdog();
            try {
                sseStreamParser.parse(
                        bodyStream,
                        handle::onParserEvent,
                        handle::isCancelledOrStopped,
                        handle::resetIdleWatchdog,
                        request.apiKey());
            } finally {
                handle.cancelIdleWatchdog();
                closeQuietly(bodyStream);
                if (!handle.isDone()) {
                    if (handle.isCancelled()) {
                        handle.emitTerminal(new StreamEvent.Cancelled());
                    } else if (handle.isTimedOut()) {
                        handle.emitIdleTimeoutFailure();
                    } else {
                        handle.emitTerminal(new StreamEvent.Failed(new AiProviderException(
                                ErrorCode.NETWORK_ERROR, 0, "Stream ended without terminal event")));
                    }
                }
            }
        }, streamExecutor);

        return handle;
    }

    private String serializeChatRequest(ChatRequest request) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", request.modelId());
        root.put("stream", true);

        ArrayNode messagesNode = root.putArray("messages");
        if (!request.systemPrompt().isBlank()) {
            ObjectNode systemNode = messagesNode.addObject();
            systemNode.put("role", "system");
            systemNode.put("content", request.systemPrompt());
        }

        for (ChatMessage message : request.messages()) {
            ObjectNode msgNode = messagesNode.addObject();
            msgNode.put("role", message.role().apiValue());
            ImageAttachment image = message.image();
            if (image == null) {
                msgNode.put("content", message.text());
            } else {
                ArrayNode contentParts = msgNode.putArray("content");
                ObjectNode textPart = contentParts.addObject();
                textPart.put("type", "text");
                textPart.put("text", message.text());

                ObjectNode imagePart = contentParts.addObject();
                imagePart.put("type", "image_url");
                ObjectNode imageUrl = imagePart.putObject("image_url");
                imageUrl.put("url", image.toDataUri());
            }
        }
        return root.toString();
    }

    private void applyDefaultHeaders(HttpRequest.Builder builder) {
        for (Map.Entry<String, String> entry : config.defaultHeaders().entrySet()) {
            builder.header(entry.getKey(), entry.getValue());
        }
    }

    private AiProviderException mapTransportException(Throwable throwable, String apiKey) {
        Throwable cause = unwrap(throwable);
        if (cause instanceof AiProviderException aiEx) {
            return aiEx;
        }
        String sanitizedMessage = SensitiveDataSanitizer.sanitize(cause.getMessage(), apiKey);
        if (cause instanceof HttpTimeoutException || cause instanceof HttpConnectTimeoutException) {
            return new AiProviderException(ErrorCode.TIMEOUT, 0, sanitizedMessage, cause);
        }
        return new AiProviderException(ErrorCode.NETWORK_ERROR, 0, sanitizedMessage, cause);
    }

    private static Throwable unwrap(Throwable throwable) {
        Throwable current = throwable;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String readAllQuietly(InputStream inputStream) {
        if (inputStream == null) {
            return "";
        }
        try (InputStream stream = inputStream) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.debug("Failed reading HTTP error body: {}", e.getMessage());
            return "";
        }
    }

    private static void closeQuietly(InputStream inputStream) {
        if (inputStream != null) {
            try {
                inputStream.close();
            } catch (IOException ignored) {
                // Closing a cancelled or already-closed HTTP stream may throw; ignore safely.
            }
        }
    }

    private final class ActiveStreamHandle implements StreamHandle {

        private final StreamListener listener;
        private final String apiKeyForSanitization;
        // ReentrantLock avoids Java 21 virtual-thread carrier pinning if a listener blocks.
        private final ReentrantLock eventLock = new ReentrantLock();
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicBoolean timedOut = new AtomicBoolean(false);
        private final AtomicBoolean terminated = new AtomicBoolean(false);
        private final CompletableFuture<Void> completionFuture = new CompletableFuture<>();
        private final AtomicReference<CompletableFuture<HttpResponse<InputStream>>> responseFutureRef =
                new AtomicReference<>();
        private final AtomicReference<InputStream> bodyStreamRef = new AtomicReference<>();
        private final AtomicReference<ScheduledFuture<?>> idleWatchdogRef = new AtomicReference<>();

        private ActiveStreamHandle(StreamListener listener, String apiKeyForSanitization) {
            this.listener = listener;
            this.apiKeyForSanitization = apiKeyForSanitization;
        }

        void attachResponseFuture(CompletableFuture<HttpResponse<InputStream>> future) {
            responseFutureRef.set(future);
            if (cancelled.get()) {
                future.cancel(true);
            }
        }

        void attachBodyStream(InputStream stream) {
            bodyStreamRef.set(stream);
            if (isCancelledOrStopped()) {
                closeQuietly(stream);
            }
        }

        boolean isCancelledOrStopped() {
            return cancelled.get() || timedOut.get() || terminated.get();
        }

        boolean isTimedOut() {
            return timedOut.get();
        }

        void emitIdleTimeoutFailure() {
            emitTerminal(new StreamEvent.Failed(new AiProviderException(
                    ErrorCode.TIMEOUT,
                    0,
                    SensitiveDataSanitizer.sanitize(
                            "Stream idle timeout after " + config.streamIdleTimeout().toMillis() + " ms",
                            apiKeyForSanitization))));
        }

        void resetIdleWatchdog() {
            if (isCancelledOrStopped()) {
                return;
            }
            ScheduledFuture<?> nextTask = timeoutScheduler.schedule(
                    this::onIdleTimeout,
                    config.streamIdleTimeout().toMillis(),
                    TimeUnit.MILLISECONDS);
            ScheduledFuture<?> previous = idleWatchdogRef.getAndSet(nextTask);
            if (previous != null) {
                previous.cancel(false);
            }
            if (isCancelledOrStopped()) {
                nextTask.cancel(false);
            }
        }

        void cancelIdleWatchdog() {
            ScheduledFuture<?> existing = idleWatchdogRef.getAndSet(null);
            if (existing != null) {
                existing.cancel(false);
            }
        }

        private void onIdleTimeout() {
            if (!timedOut.compareAndSet(false, true)) {
                return;
            }
            closeQuietly(bodyStreamRef.get());
            emitIdleTimeoutFailure();
        }

        void onParserEvent(StreamEvent event) {
            if (event instanceof StreamEvent.Delta) {
                eventLock.lock();
                try {
                    if (terminated.get() || cancelled.get() || timedOut.get()) {
                        return;
                    }
                    listener.onEvent(event);
                } finally {
                    eventLock.unlock();
                }
            } else {
                emitTerminal(event);
            }
        }

        void emitTerminal(StreamEvent terminalEvent) {
            eventLock.lock();
            try {
                if (!terminated.compareAndSet(false, true)) {
                    return;
                }
                cancelIdleWatchdog();
                try {
                    listener.onEvent(terminalEvent);
                } finally {
                    completionFuture.complete(null);
                }
            } finally {
                eventLock.unlock();
            }
        }

        @Override
        public void cancel() {
            cancelled.set(true);
            cancelIdleWatchdog();
            CompletableFuture<HttpResponse<InputStream>> responseFuture = responseFutureRef.get();
            if (responseFuture != null) {
                responseFuture.cancel(true);
            }
            closeQuietly(bodyStreamRef.get());
            emitTerminal(new StreamEvent.Cancelled());
        }

        @Override
        public boolean isDone() {
            return terminated.get();
        }

        @Override
        public boolean isCancelled() {
            return cancelled.get();
        }

        @Override
        public CompletableFuture<Void> completionFuture() {
            return completionFuture;
        }
    }
}
