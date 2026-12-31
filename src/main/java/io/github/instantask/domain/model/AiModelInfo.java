package io.github.instantask.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record AiModelInfo(
        String id,
        String displayName,
        ProviderId providerId,
        Instant createdAt
) {
    public AiModelInfo {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Model id must not be null or blank");
        }
        id = id.trim();
        displayName = (displayName == null || displayName.isBlank()) ? id : displayName.trim();
        Objects.requireNonNull(providerId, "providerId must not be null");
    }

    public Optional<Instant> createdAtOptional() {
        return Optional.ofNullable(createdAt);
    }
}
