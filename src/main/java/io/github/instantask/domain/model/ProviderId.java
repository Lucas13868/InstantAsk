package io.github.instantask.domain.model;

import java.util.Locale;

public enum ProviderId {
    OPENAI("openai"),
    OPENROUTER("openrouter");

    private final String id;

    ProviderId(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static ProviderId fromId(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Provider id must not be null or blank");
        }
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        for (ProviderId provider : values()) {
            if (provider.id.equals(normalized)) {
                return provider;
            }
        }
        throw new IllegalArgumentException("Unknown provider id: " + id);
    }
}
