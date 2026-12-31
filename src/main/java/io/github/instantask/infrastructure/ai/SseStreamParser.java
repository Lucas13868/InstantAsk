package io.github.instantask.infrastructure.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.model.StreamEvent;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import io.github.instantask.domain.port.StreamListener;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.BooleanSupplier;

public final class SseStreamParser {

    private final ObjectMapper objectMapper;
    private final HttpErrorClassifier errorClassifier;

    public SseStreamParser(ObjectMapper objectMapper, HttpErrorClassifier errorClassifier) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.errorClassifier = Objects.requireNonNull(errorClassifier, "errorClassifier must not be null");
    }

    public void parse(
            InputStream inputStream,
            StreamListener listener,
            BooleanSupplier isCancelled,
            Runnable onActivity,
            String apiKeyForSanitization) {
        Objects.requireNonNull(inputStream, "inputStream must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        Objects.requireNonNull(isCancelled, "isCancelled must not be null");
        Objects.requireNonNull(onActivity, "onActivity must not be null");

        StringBuilder eventDataBuffer = new StringBuilder();
        String lastFinishReason = null;
        boolean terminated = false;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            while (!isCancelled.getAsBoolean() && (line = reader.readLine()) != null) {
                onActivity.run();

                if (line.isEmpty()) {
                    if (!eventDataBuffer.isEmpty()) {
                        DispatchResult result = dispatchPayload(
                                eventDataBuffer.toString(),
                                listener,
                                isCancelled,
                                lastFinishReason,
                                apiKeyForSanitization);
                        eventDataBuffer.setLength(0);
                        lastFinishReason = result.finishReason();
                        if (result.terminated()) {
                            terminated = true;
                            break;
                        }
                    }
                    continue;
                }

                if (line.startsWith(":")) {
                    continue;
                }

                if (line.startsWith("data:")) {
                    String payloadLine = line.substring("data:".length());
                    if (payloadLine.startsWith(" ")) {
                        payloadLine = payloadLine.substring(1);
                    }
                    if (!eventDataBuffer.isEmpty()) {
                        eventDataBuffer.append('\n');
                    }
                    eventDataBuffer.append(payloadLine);
                }
            }

            if (!terminated && !isCancelled.getAsBoolean() && !eventDataBuffer.isEmpty()) {
                DispatchResult result = dispatchPayload(
                        eventDataBuffer.toString(),
                        listener,
                        isCancelled,
                        lastFinishReason,
                        apiKeyForSanitization);
                lastFinishReason = result.finishReason();
                terminated = result.terminated();
            }

            if (!terminated && !isCancelled.getAsBoolean()) {
                if (lastFinishReason != null) {
                    listener.onEvent(new StreamEvent.Completed(lastFinishReason));
                } else {
                    listener.onEvent(new StreamEvent.Failed(
                            new AiProviderException(
                                    ErrorCode.NETWORK_ERROR,
                                    0,
                                    "Stream closed unexpectedly before completion")));
                }
            }
        } catch (IOException e) {
            if (!isCancelled.getAsBoolean()) {
                listener.onEvent(new StreamEvent.Failed(
                        new AiProviderException(
                                ErrorCode.NETWORK_ERROR,
                                0,
                                SensitiveDataSanitizer.sanitize(e.getMessage(), apiKeyForSanitization),
                                e)));
            }
        }
    }

    private DispatchResult dispatchPayload(
            String rawPayload,
            StreamListener listener,
            BooleanSupplier isCancelled,
            String currentFinishReason,
            String apiKeyForSanitization) {
        if (isCancelled.getAsBoolean()) {
            return new DispatchResult(currentFinishReason, true);
        }
        String trimmed = rawPayload.trim();
        if (trimmed.isEmpty()) {
            return new DispatchResult(currentFinishReason, false);
        }
        if ("[DONE]".equals(trimmed)) {
            listener.onEvent(new StreamEvent.Completed(currentFinishReason));
            return new DispatchResult(currentFinishReason, true);
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(trimmed);
        } catch (Exception e) {
            listener.onEvent(new StreamEvent.Failed(
                    new AiProviderException(
                            ErrorCode.INVALID_RESPONSE,
                            0,
                            "Malformed JSON in SSE event",
                            e)));
            return new DispatchResult(currentFinishReason, true);
        }

        if (root.has("error") && !root.path("error").isNull()) {
            AiProviderException classified = errorClassifier.classifyErrorNode(
                    root.path("error"), apiKeyForSanitization);
            listener.onEvent(new StreamEvent.Failed(classified));
            return new DispatchResult(currentFinishReason, true);
        }

        String updatedFinishReason = currentFinishReason;
        JsonNode choices = root.path("choices");
        if (choices.isArray() && !choices.isEmpty()) {
            JsonNode firstChoice = choices.get(0);
            JsonNode contentNode = firstChoice.path("delta").path("content");
            if (contentNode.isTextual()) {
                String text = contentNode.asText();
                if (!text.isEmpty() && !isCancelled.getAsBoolean()) {
                    listener.onEvent(new StreamEvent.Delta(text));
                }
            }
            JsonNode finishReasonNode = firstChoice.path("finish_reason");
            if (finishReasonNode.isTextual() && !finishReasonNode.asText().isBlank()) {
                updatedFinishReason = finishReasonNode.asText().trim();
            }
        }
        return new DispatchResult(updatedFinishReason, false);
    }

    private record DispatchResult(String finishReason, boolean terminated) {
    }
}
