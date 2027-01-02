package io.github.instantask.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ChatMessage;
import io.github.instantask.domain.model.ChatRequest;
import io.github.instantask.domain.model.ImageAttachment;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.model.StreamEvent;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import io.github.instantask.domain.port.StreamHandle;
import io.github.instantask.domain.service.OpenAiVisionModelFilter;
import java.io.OutputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OpenAiCompatibleProviderIntegrationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private LocalAiMockServer server;
    private HttpClient httpClient;
    private ExecutorService streamExecutor;
    private ScheduledExecutorService timeoutScheduler;

    @BeforeEach
    void setUp() throws Exception {
        server = new LocalAiMockServer();
        httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        streamExecutor = Executors.newVirtualThreadPerTaskExecutor();
        timeoutScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "test-ai-timeout");
            thread.setDaemon(true);
            return thread;
        });
    }

    @AfterEach
    void tearDown() {
        server.close();
        streamExecutor.shutdownNow();
        timeoutScheduler.shutdownNow();
        httpClient.close();
    }

    @Test
    void streamsMultimodalAndFollowUpRequestAndReconstructsFragmentedUtf8Chunks() throws Exception {
        server.on("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                byte[] fullSse = (
                        "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"},\"finish_reason\":null}]}\n\n"
                        + "data: {\"choices\":[{\"delta\":{\"content\":\"Explicação: café 🚀\"},\"finish_reason\":null}]}\n\n"
                        + "data: {\"choices\":[{\"delta\":{\"content\":\" — O(n log n)\"},\"finish_reason\":\"stop\"}]}\n\n"
                        + "data: [DONE]\n\n"
                ).getBytes(StandardCharsets.UTF_8);

                // Deliberately fragment across arbitrary 5-byte boundaries (splitting multibyte UTF-8 characters)
                for (int offset = 0; offset < fullSse.length; offset += 5) {
                    int length = Math.min(5, fullSse.length - offset);
                    out.write(fullSse, offset, length);
                    out.flush();
                }
            }
        });

        OpenAiCompatibleProvider provider = createOpenAiProvider(Duration.ofSeconds(5), Duration.ofSeconds(5));
        byte[] imageBytes = "jpeg-image-bytes".getBytes(StandardCharsets.UTF_8);
        ImageAttachment image = new ImageAttachment(imageBytes, "image/jpeg");
        ChatRequest request = new ChatRequest(
                "sk-test-openai-key",
                "gpt-4o",
                "You are a senior engineer.",
                List.of(
                        ChatMessage.userWithImage("Explain this code", image),
                        ChatMessage.assistant("It implements merge sort."),
                        ChatMessage.user("What is its time complexity?")
                ));

        List<StreamEvent> events = new CopyOnWriteArrayList<>();
        StreamHandle handle = provider.streamChat(request, events::add);
        handle.completionFuture().get(5, TimeUnit.SECONDS);

        assertThat(handle.isDone()).isTrue();
        assertThat(handle.isCancelled()).isFalse();
        assertThat(events).containsExactly(
                new StreamEvent.Delta("Explicação: café 🚀"),
                new StreamEvent.Delta(" — O(n log n)"),
                new StreamEvent.Completed("stop"));

        assertThat(server.requests()).hasSize(1);
        LocalAiMockServer.CapturedRequest captured = server.requests().getFirst();
        assertThat(captured.method()).isEqualTo("POST");
        assertThat(captured.path()).isEqualTo("/v1/chat/completions");
        assertThat(captured.firstHeader("Authorization")).isEqualTo("Bearer sk-test-openai-key");
        assertThat(captured.firstHeader("Accept")).isEqualTo("text/event-stream");

        JsonNode payload = objectMapper.readTree(captured.body());
        assertThat(payload.path("model").asText()).isEqualTo("gpt-4o");
        assertThat(payload.path("stream").asBoolean()).isTrue();
        assertThat(payload.has("temperature")).isFalse();
        assertThat(payload.has("max_tokens")).isFalse();
        assertThat(payload.has("top_p")).isFalse();

        JsonNode messages = payload.path("messages");
        assertThat(messages).hasSize(4);
        assertThat(messages.get(0).path("role").asText()).isEqualTo("system");
        assertThat(messages.get(0).path("content").asText()).isEqualTo("You are a senior engineer.");

        JsonNode firstUserContent = messages.get(1).path("content");
        assertThat(messages.get(1).path("role").asText()).isEqualTo("user");
        assertThat(firstUserContent.isArray()).isTrue();
        assertThat(firstUserContent.get(0).path("type").asText()).isEqualTo("text");
        assertThat(firstUserContent.get(0).path("text").asText()).isEqualTo("Explain this code");
        assertThat(firstUserContent.get(1).path("type").asText()).isEqualTo("image_url");
        assertThat(firstUserContent.get(1).path("image_url").path("url").asText())
                .isEqualTo("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(imageBytes));

        assertThat(messages.get(2).path("role").asText()).isEqualTo("assistant");
        assertThat(messages.get(2).path("content").asText()).isEqualTo("It implements merge sort.");

        assertThat(messages.get(3).path("role").asText()).isEqualTo("user");
        assertThat(messages.get(3).path("content").asText()).isEqualTo("What is its time complexity?");
    }

    @Test
    void omitsSystemMessageWhenSystemPromptIsEmpty() throws Exception {
        server.on("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"OK\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
                        .getBytes(StandardCharsets.UTF_8));
            }
        });

        OpenAiCompatibleProvider provider = createOpenAiProvider(Duration.ofSeconds(5), Duration.ofSeconds(5));
        ChatRequest request = new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Hello")));

        List<StreamEvent> events = new CopyOnWriteArrayList<>();
        provider.streamChat(request, events::add).completionFuture().get(5, TimeUnit.SECONDS);

        JsonNode payload = objectMapper.readTree(server.requests().getFirst().body());
        assertThat(payload.path("messages")).hasSize(1);
        assertThat(payload.path("messages").get(0).path("role").asText()).isEqualTo("user");
    }

    @Test
    void openRouterSendsRequiredHeadersAndKeepAliveCommentsResetStreamIdleWatchdog() throws Exception {
        server.on("/api/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                // 4 keep-alive comments spaced 120ms apart (480ms total > 350ms idle timeout)
                for (int i = 0; i < 4; i++) {
                    out.write(": OPENROUTER PROCESSING\n\n".getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    Thread.sleep(120);
                }
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"Ready\"},\"finish_reason\":\"stop\"}]}\n\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        OpenAiCompatibleProvider provider = createOpenRouterProvider(
                Duration.ofSeconds(5), Duration.ofMillis(350));
        ChatRequest request = new ChatRequest(
                "sk-or-v1-test-key", "openai/gpt-4o", "", List.of(ChatMessage.user("Ping")));

        List<StreamEvent> events = new CopyOnWriteArrayList<>();
        provider.streamChat(request, events::add).completionFuture().get(5, TimeUnit.SECONDS);

        assertThat(events).containsExactly(
                new StreamEvent.Delta("Ready"),
                new StreamEvent.Completed("stop"));

        LocalAiMockServer.CapturedRequest captured = server.requests().getFirst();
        assertThat(captured.firstHeader("Authorization")).isEqualTo("Bearer sk-or-v1-test-key");
        assertThat(captured.firstHeader("HTTP-Referer")).isEqualTo("https://github.com/Lucas13868/InstantAsk");
        assertThat(captured.firstHeader("X-Title")).isEqualTo("InstantAsk");
    }

    @Test
    void cancelsActiveStreamIdempotentlyWithoutEmittingFailureOrLateDeltas() throws Exception {
        CountDownLatch releaseServer = new CountDownLatch(1);
        server.on("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"Início\"},\"finish_reason\":null}]}\n\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
                releaseServer.await(5, TimeUnit.SECONDS);
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"Nunca deve chegar\"},\"finish_reason\":\"stop\"}]}\n\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (Exception ignored) {
                // Expected when client closes the socket on cancel
            }
        });

        OpenAiCompatibleProvider provider = createOpenAiProvider(Duration.ofSeconds(5), Duration.ofSeconds(5));
        ChatRequest request = new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Long answer")));

        List<StreamEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch firstDeltaReceived = new CountDownLatch(1);

        StreamHandle handle = provider.streamChat(request, event -> {
            events.add(event);
            if (event instanceof StreamEvent.Delta) {
                firstDeltaReceived.countDown();
            }
        });

        assertThat(firstDeltaReceived.await(3, TimeUnit.SECONDS)).isTrue();
        handle.cancel();
        handle.cancel(); // idempotent

        handle.completionFuture().get(3, TimeUnit.SECONDS);
        releaseServer.countDown();

        assertThat(handle.isCancelled()).isTrue();
        assertThat(handle.isDone()).isTrue();
        assertThat(events).containsExactly(
                new StreamEvent.Delta("Início"),
                new StreamEvent.Cancelled());
    }

    @Test
    void cancelsCleanlyBeforeHttpHeadersArrive() throws Exception {
        CountDownLatch requestArrived = new CountDownLatch(1);
        CountDownLatch releaseServer = new CountDownLatch(1);
        server.on("/pending/chat/completions", exchange -> {
            requestArrived.countDown();
            try {
                releaseServer.await(5, TimeUnit.SECONDS);
                LocalAiMockServer.sendJson(exchange, 200, "{}");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        OpenAiCompatibleProvider provider = createOpenAiProviderAt(
                "/pending", Duration.ofSeconds(5), Duration.ofSeconds(5));
        List<StreamEvent> events = new CopyOnWriteArrayList<>();

        StreamHandle handle = provider.streamChat(
                new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Wait"))),
                events::add);

        assertThat(requestArrived.await(3, TimeUnit.SECONDS)).isTrue();
        handle.cancel();
        handle.completionFuture().get(3, TimeUnit.SECONDS);
        releaseServer.countDown();

        assertThat(handle.isCancelled()).isTrue();
        assertThat(handle.isDone()).isTrue();
        assertThat(events).containsExactly(new StreamEvent.Cancelled());
    }

    @Test
    void mapsConnectionRefusedToNetworkErrorForBothStreamingAndModelList() throws Exception {
        LocalAiMockServer closedServer = new LocalAiMockServer();
        java.net.URI deadUri = closedServer.baseUri("/v1");
        closedServer.close();

        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                new ProviderEndpointConfig(
                        ProviderId.OPENAI,
                        deadUri,
                        Map.of(),
                        true,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(2)),
                httpClient,
                objectMapper,
                new OpenAiModelListParser(objectMapper, new OpenAiVisionModelFilter()),
                streamExecutor,
                timeoutScheduler);

        assertThatThrownBy(() -> provider.listVisionModels("sk-test").get(3, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(ErrorCode.NETWORK_ERROR);

        List<StreamEvent> events = new CopyOnWriteArrayList<>();
        provider.streamChat(
                new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Hi"))),
                events::add).completionFuture().get(3, TimeUnit.SECONDS);

        assertThat(events).hasSize(1);
        assertThat(((StreamEvent.Failed) events.getFirst()).error().errorCode())
                .isEqualTo(ErrorCode.NETWORK_ERROR);
    }

    @ParameterizedTest
    @CsvSource({
            "401, UNAUTHORIZED, '{\"error\":{\"message\":\"Invalid API key sk-secret-echo-12345\"}}'",
            "402, PAYMENT_REQUIRED, '{\"error\":{\"message\":\"Insufficient credits\"}}'",
            "404, MODEL_NOT_FOUND, '{\"error\":{\"message\":\"Model not found\",\"code\":\"model_not_found\"}}'",
            "429, RATE_LIMITED, '{\"error\":{\"message\":\"Too many requests\"}}'",
            "500, SERVER_ERROR, '{\"error\":{\"message\":\"Internal server error\"}}'",
            "400, UNSUPPORTED_VISION, '{\"error\":{\"message\":\"This model does not support image input\"}}'"
    })
    void mapsHttpErrorResponsesAccuratelyAndSanitizesApiKey(
            int status,
            ErrorCode expectedCode,
            String body) throws Exception {
        server.on("/v1/chat/completions", exchange -> LocalAiMockServer.sendJson(exchange, status, body));

        OpenAiCompatibleProvider provider = createOpenAiProvider(Duration.ofSeconds(5), Duration.ofSeconds(5));
        ChatRequest request = new ChatRequest(
                "sk-secret-echo-12345", "gpt-4o", "", List.of(ChatMessage.user("Hi")));

        List<StreamEvent> events = new CopyOnWriteArrayList<>();
        provider.streamChat(request, events::add).completionFuture().get(5, TimeUnit.SECONDS);

        assertThat(events).hasSize(1);
        assertThat(events.getFirst()).isInstanceOf(StreamEvent.Failed.class);
        AiProviderException error = ((StreamEvent.Failed) events.getFirst()).error();
        assertThat(error.errorCode()).isEqualTo(expectedCode);
        assertThat(error.httpStatus()).isEqualTo(status);
        assertThat(error.getMessage()).doesNotContain("sk-secret-echo-12345");
        assertThat(error.providerMessage().orElse("")).doesNotContain("sk-secret-echo-12345");
    }

    @Test
    void handlesTruncatedStreamAndMidStreamErrorOverHttp() throws Exception {
        server.on("/truncated/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"Part 1\"},\"finish_reason\":null}]}\n\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        });
        server.on("/miderror/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"Before error\"},\"finish_reason\":null}]}\n\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.write("data: {\"error\":{\"message\":\"Upstream rate limit for sk-mid-secret-999\",\"code\":429}}\n\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        });

        OpenAiCompatibleProvider truncatedProvider = createOpenAiProviderAt(
                "/truncated", Duration.ofSeconds(5), Duration.ofSeconds(5));
        List<StreamEvent> truncatedEvents = new CopyOnWriteArrayList<>();
        truncatedProvider.streamChat(
                new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Hi"))),
                truncatedEvents::add).completionFuture().get(5, TimeUnit.SECONDS);

        assertThat(truncatedEvents).hasSize(2);
        assertThat(truncatedEvents.get(0)).isEqualTo(new StreamEvent.Delta("Part 1"));
        assertThat(((StreamEvent.Failed) truncatedEvents.get(1)).error().errorCode())
                .isEqualTo(ErrorCode.NETWORK_ERROR);

        OpenAiCompatibleProvider midErrorProvider = createOpenAiProviderAt(
                "/miderror", Duration.ofSeconds(5), Duration.ofSeconds(5));
        List<StreamEvent> midErrorEvents = new CopyOnWriteArrayList<>();
        midErrorProvider.streamChat(
                new ChatRequest("sk-mid-secret-999", "gpt-4o", "", List.of(ChatMessage.user("Hi"))),
                midErrorEvents::add).completionFuture().get(5, TimeUnit.SECONDS);

        assertThat(midErrorEvents).hasSize(2);
        assertThat(midErrorEvents.get(0)).isEqualTo(new StreamEvent.Delta("Before error"));
        AiProviderException midError = ((StreamEvent.Failed) midErrorEvents.get(1)).error();
        assertThat(midError.errorCode()).isEqualTo(ErrorCode.RATE_LIMITED);
        assertThat(midError.providerMessage().orElse("")).doesNotContain("sk-mid-secret-999");
    }

    @Test
    void failsWithTimeoutOnSlowHeadersAndIdleStream() throws Exception {
        CountDownLatch slowHeaderRelease = new CountDownLatch(1);
        server.on("/slow/models", exchange -> {
            try {
                slowHeaderRelease.await(3, TimeUnit.SECONDS);
                LocalAiMockServer.sendJson(exchange, 200, "{\"data\":[]}");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.on("/slow/chat/completions", exchange -> {
            try {
                slowHeaderRelease.await(3, TimeUnit.SECONDS);
                LocalAiMockServer.sendJson(exchange, 200, "{}");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.on("/idle/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"Stalled...\"},\"finish_reason\":null}]}\n\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.flush();
                slowHeaderRelease.await(3, TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // Closed by client idle timeout
            }
        });

        OpenAiCompatibleProvider slowProvider = createOpenAiProviderAt(
                "/slow", Duration.ofMillis(250), Duration.ofMillis(250));

        assertThatThrownBy(() -> slowProvider.listVisionModels("sk-test").get(3, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(ErrorCode.TIMEOUT);

        List<StreamEvent> headerTimeoutEvents = new CopyOnWriteArrayList<>();
        slowProvider.streamChat(
                new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Hi"))),
                headerTimeoutEvents::add).completionFuture().get(3, TimeUnit.SECONDS);
        assertThat(headerTimeoutEvents).hasSize(1);
        assertThat(((StreamEvent.Failed) headerTimeoutEvents.getFirst()).error().errorCode())
                .isEqualTo(ErrorCode.TIMEOUT);

        OpenAiCompatibleProvider idleProvider = createOpenAiProviderAt(
                "/idle", Duration.ofSeconds(3), Duration.ofMillis(250));
        List<StreamEvent> idleTimeoutEvents = new CopyOnWriteArrayList<>();
        idleProvider.streamChat(
                new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Hi"))),
                idleTimeoutEvents::add).completionFuture().get(3, TimeUnit.SECONDS);

        slowHeaderRelease.countDown();

        assertThat(idleTimeoutEvents).hasSize(2);
        assertThat(idleTimeoutEvents.get(0)).isEqualTo(new StreamEvent.Delta("Stalled..."));
        assertThat(((StreamEvent.Failed) idleTimeoutEvents.get(1)).error().errorCode())
                .isEqualTo(ErrorCode.TIMEOUT);
    }

    @Test
    void mapsHttpErrorOnListVisionModels() {
        server.on("/err/models", exchange -> LocalAiMockServer.sendJson(
                exchange, 401, "{\"error\":{\"message\":\"Bad key sk-list-secret-777\"}}"));

        OpenAiCompatibleProvider provider = createOpenAiProviderAt(
                "/err", Duration.ofSeconds(5), Duration.ofSeconds(5));

        assertThatThrownBy(() -> provider.listVisionModels("sk-list-secret-777").get(3, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class)
                .satisfies(ex -> {
                    AiProviderException aiEx = (AiProviderException) ex;
                    assertThat(aiEx.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
                    assertThat(aiEx.httpStatus()).isEqualTo(401);
                    assertThat(aiEx.providerMessage().orElse("")).doesNotContain("sk-list-secret-777");
                });
    }

    @Test
    void listsDynamicVisionModelsForOpenAiAndRequiresApiKey() throws Exception {
        server.on("/v1/models", exchange -> LocalAiMockServer.sendJson(exchange, 200, """
                {
                  "object": "list",
                  "data": [
                    {"id": "gpt-4o", "created": 1715367049, "owned_by": "system"},
                    {"id": "gpt-4o-2024-08-06", "created": 1722814719, "owned_by": "system"},
                    {"id": "whisper-1", "created": 1730000000, "owned_by": "openai-internal"},
                    {"id": "gpt-4.1", "created": 1744600000, "owned_by": "system"},
                    {"id": "dall-e-3", "created": 1745000000, "owned_by": "system"}
                  ]
                }
                """));

        OpenAiCompatibleProvider provider = createOpenAiProvider(Duration.ofSeconds(5), Duration.ofSeconds(5));

        assertThatThrownBy(() -> provider.listVisionModels("   ").get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(ErrorCode.MISSING_API_KEY);
        assertThat(server.requests()).isEmpty();

        List<AiModelInfo> models = provider.listVisionModels("sk-openai-catalog").get(5, TimeUnit.SECONDS);
        assertThat(models).extracting(AiModelInfo::id).containsExactly("gpt-4.1", "gpt-4o");
        assertThat(server.requests()).hasSize(1);
        assertThat(server.requests().getFirst().firstHeader("Authorization"))
                .isEqualTo("Bearer sk-openai-catalog");
    }

    @Test
    void listsDynamicVisionModelsForOpenRouterWithAndWithoutApiKey() throws Exception {
        server.on("/api/v1/models", exchange -> LocalAiMockServer.sendJson(exchange, 200, """
                {
                  "data": [
                    {
                      "id": "openai/gpt-4o",
                      "name": "OpenAI: GPT-4o",
                      "architecture": {"input_modalities": ["text", "image"]}
                    },
                    {
                      "id": "meta-llama/llama-3.3-70b",
                      "name": "Meta: Llama 3.3",
                      "architecture": {"input_modalities": ["text"]}
                    },
                    {
                      "id": "anthropic/claude-3.7-sonnet",
                      "name": "Anthropic: Claude 3.7 Sonnet",
                      "architecture": {"modality": "text+image->text"}
                    }
                  ]
                }
                """));

        OpenAiCompatibleProvider provider = createOpenRouterProvider(Duration.ofSeconds(5), Duration.ofSeconds(5));

        List<AiModelInfo> publicModels = provider.listVisionModels(null).get(5, TimeUnit.SECONDS);
        assertThat(publicModels).extracting(AiModelInfo::id)
                .containsExactly("anthropic/claude-3.7-sonnet", "openai/gpt-4o");
        assertThat(server.requests().get(0).firstHeader("Authorization")).isNull();
        assertThat(server.requests().get(0).firstHeader("HTTP-Referer"))
                .isEqualTo("https://github.com/Lucas13868/InstantAsk");
        assertThat(server.requests().get(0).firstHeader("X-Title")).isEqualTo("InstantAsk");

        List<AiModelInfo> authenticatedModels = provider.listVisionModels("sk-or-v1-abc").get(5, TimeUnit.SECONDS);
        assertThat(authenticatedModels).extracting(AiModelInfo::id)
                .containsExactly("anthropic/claude-3.7-sonnet", "openai/gpt-4o");
        assertThat(server.requests().get(1).firstHeader("Authorization")).isEqualTo("Bearer sk-or-v1-abc");
    }

    @Test
    void appliesCatalogTimeoutIndependentlyFromChatResponseHeaderTimeout() throws Exception {
        server.on("/split/models", exchange -> {
            try {
                Thread.sleep(350);
                LocalAiMockServer.sendJson(exchange, 200, "{\"data\":[]}");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.on("/split/chat/completions", exchange -> {
            try {
                Thread.sleep(350);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write("data: {\"choices\":[{\"delta\":{\"content\":\"Slow header OK\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
                            .getBytes(StandardCharsets.UTF_8));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                new ProviderEndpointConfig(
                        ProviderId.OPENAI,
                        server.baseUri("/split"),
                        Map.of(),
                        true,
                        Duration.ofSeconds(3),
                        Duration.ofMillis(150),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(2)),
                httpClient,
                objectMapper,
                new OpenAiModelListParser(objectMapper, new OpenAiVisionModelFilter()),
                streamExecutor,
                timeoutScheduler);

        assertThatThrownBy(() -> provider.listVisionModels("sk-test").get(3, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(ErrorCode.TIMEOUT);

        List<StreamEvent> events = new CopyOnWriteArrayList<>();
        provider.streamChat(
                new ChatRequest("sk-test", "gpt-4o", "", List.of(ChatMessage.user("Hi"))),
                events::add).completionFuture().get(3, TimeUnit.SECONDS);

        assertThat(events).containsExactly(
                new StreamEvent.Delta("Slow header OK"),
                new StreamEvent.Completed("stop"));
    }

    private OpenAiCompatibleProvider createOpenAiProvider(Duration requestTimeout, Duration idleTimeout) {
        return createOpenAiProviderAt("/v1", requestTimeout, idleTimeout);
    }

    private OpenAiCompatibleProvider createOpenAiProviderAt(
            String basePath, Duration requestTimeout, Duration idleTimeout) {
        ProviderEndpointConfig config = new ProviderEndpointConfig(
                ProviderId.OPENAI,
                server.baseUri(basePath),
                Map.of(),
                true,
                Duration.ofSeconds(3),
                requestTimeout,
                requestTimeout,
                idleTimeout);
        return new OpenAiCompatibleProvider(
                config,
                httpClient,
                objectMapper,
                new OpenAiModelListParser(objectMapper, new OpenAiVisionModelFilter()),
                streamExecutor,
                timeoutScheduler);
    }

    private OpenAiCompatibleProvider createOpenRouterProvider(Duration requestTimeout, Duration idleTimeout) {
        ProviderEndpointConfig config = new ProviderEndpointConfig(
                ProviderId.OPENROUTER,
                server.baseUri("/api/v1"),
                Map.of(
                        "HTTP-Referer", ProviderEndpointConfig.DEFAULT_OPENROUTER_REFERER,
                        "X-Title", ProviderEndpointConfig.DEFAULT_OPENROUTER_TITLE),
                false,
                Duration.ofSeconds(3),
                requestTimeout,
                requestTimeout,
                idleTimeout);
        return new OpenAiCompatibleProvider(
                config,
                httpClient,
                objectMapper,
                new OpenRouterModelListParser(objectMapper),
                streamExecutor,
                timeoutScheduler);
    }
}
