package io.github.instantask.infrastructure.ai;

import java.util.regex.Pattern;

public final class SensitiveDataSanitizer {

    private static final String REDACTED = "[REDACTED]";
    private static final int MAX_LENGTH = 500;

    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)Bearer\\s+[^\\s\"',;]+");
    private static final Pattern SECRET_KEY_PATTERN = Pattern.compile("\\bsk-[A-Za-z0-9_-]{8,}");
    private static final Pattern WHITESPACE_RUN = Pattern.compile("[\\r\\n\\t]+");

    private SensitiveDataSanitizer() {
    }

    public static String sanitize(String rawText, String apiKey) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        String sanitized = rawText;
        if (apiKey != null && !apiKey.isBlank()) {
            sanitized = sanitized.replace(apiKey.trim(), REDACTED);
        }
        sanitized = BEARER_PATTERN.matcher(sanitized).replaceAll("Bearer " + REDACTED);
        sanitized = SECRET_KEY_PATTERN.matcher(sanitized).replaceAll(REDACTED);
        sanitized = WHITESPACE_RUN.matcher(sanitized).replaceAll(" ").trim();
        if (sanitized.length() > MAX_LENGTH) {
            return sanitized.substring(0, MAX_LENGTH - 3) + "...";
        }
        return sanitized;
    }
}
