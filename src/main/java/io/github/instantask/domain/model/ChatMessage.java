package io.github.instantask.domain.model;

import java.util.Objects;
import java.util.Optional;

public record ChatMessage(ChatRole role, String text, ImageAttachment image) {

    public ChatMessage {
        Objects.requireNonNull(role, "role must not be null");
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Message text must not be null or blank");
        }
        text = text.trim();
        if (image != null && role != ChatRole.USER) {
            throw new IllegalArgumentException("Only USER messages may carry an image attachment");
        }
    }

    public static ChatMessage user(String text) {
        return new ChatMessage(ChatRole.USER, text, null);
    }

    public static ChatMessage userWithImage(String text, ImageAttachment image) {
        Objects.requireNonNull(image, "image must not be null");
        return new ChatMessage(ChatRole.USER, text, image);
    }

    public static ChatMessage assistant(String text) {
        return new ChatMessage(ChatRole.ASSISTANT, text, null);
    }

    public Optional<ImageAttachment> imageOptional() {
        return Optional.ofNullable(image);
    }
}
