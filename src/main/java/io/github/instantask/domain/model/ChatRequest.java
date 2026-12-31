package io.github.instantask.domain.model;

import java.util.List;
import java.util.Objects;

public record ChatRequest(
        String apiKey,
        String modelId,
        String systemPrompt,
        List<ChatMessage> messages
) {
    public ChatRequest {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("apiKey must not be null or blank");
        }
        apiKey = apiKey.trim();

        if (modelId == null || modelId.isBlank()) {
            throw new IllegalArgumentException("modelId must not be null or blank");
        }
        modelId = modelId.trim();

        systemPrompt = systemPrompt == null ? "" : systemPrompt.trim();

        Objects.requireNonNull(messages, "messages must not be null");
        if (messages.isEmpty()) {
            throw new IllegalArgumentException("messages must not be empty");
        }
        messages = List.copyOf(messages);
        if (messages.getFirst().role() != ChatRole.USER) {
            throw new IllegalArgumentException("First chat message must have role USER");
        }
        if (messages.getLast().role() != ChatRole.USER) {
            throw new IllegalArgumentException("Last chat message must have role USER");
        }
    }

    @Override
    public String toString() {
        return "ChatRequest[apiKey=[REDACTED], modelId=" + modelId
                + ", systemPromptLength=" + systemPrompt.length()
                + ", messageCount=" + messages.size() + "]";
    }
}
