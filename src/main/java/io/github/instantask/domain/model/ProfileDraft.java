package io.github.instantask.domain.model;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

public record ProfileDraft(
        String name,
        ProfileIcon icon,
        String color,
        String personality,
        String instruction
) {
    public static final int MAX_NAME_LENGTH = 80;
    public static final int MAX_TEXT_LENGTH = 4000;
    private static final Pattern HEX_COLOR_PATTERN = Pattern.compile("^#[0-9A-F]{6}$");

    public ProfileDraft {
        name = validateRequiredText(name, "name", MAX_NAME_LENGTH);
        Objects.requireNonNull(icon, "icon must not be null");
        color = validateHexColor(color);
        personality = validateOptionalText(personality, "personality", MAX_TEXT_LENGTH);
        instruction = validateRequiredText(instruction, "instruction", MAX_TEXT_LENGTH);
    }

    static String validateRequiredText(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    static String validateOptionalText(String value, String fieldName, int maxLength) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    static String validateHexColor(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("color must not be null or blank");
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!HEX_COLOR_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("color must match #RRGGBB format: " + value);
        }
        return normalized;
    }
}
