package io.github.instantask.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Profile(
        UUID id,
        String name,
        ProfileIcon icon,
        String color,
        String personality,
        String instruction,
        int sortOrder,
        Instant createdAt,
        Instant updatedAt
) {
    public Profile {
        Objects.requireNonNull(id, "id must not be null");
        name = ProfileDraft.validateRequiredText(name, "name", ProfileDraft.MAX_NAME_LENGTH);
        Objects.requireNonNull(icon, "icon must not be null");
        color = ProfileDraft.validateHexColor(color);
        personality = ProfileDraft.validateOptionalText(personality, "personality", ProfileDraft.MAX_TEXT_LENGTH);
        instruction = ProfileDraft.validateRequiredText(instruction, "instruction", ProfileDraft.MAX_TEXT_LENGTH);
        if (sortOrder < 0) {
            throw new IllegalArgumentException("sortOrder must be >= 0, got " + sortOrder);
        }
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public Profile withDraft(ProfileDraft draft, Instant updatedTimestamp) {
        Objects.requireNonNull(draft, "draft must not be null");
        Objects.requireNonNull(updatedTimestamp, "updatedTimestamp must not be null");
        return new Profile(
                id,
                draft.name(),
                draft.icon(),
                draft.color(),
                draft.personality(),
                draft.instruction(),
                sortOrder,
                createdAt,
                updatedTimestamp);
    }

    public Profile withSortOrder(int newSortOrder) {
        return new Profile(
                id,
                name,
                icon,
                color,
                personality,
                instruction,
                newSortOrder,
                createdAt,
                updatedAt);
    }
}
