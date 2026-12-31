package io.github.instantask.domain.port;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public class AiProviderException extends RuntimeException {

    public enum ErrorCode {
        MISSING_API_KEY,
        UNAUTHORIZED,
        PAYMENT_REQUIRED,
        RATE_LIMITED,
        MODEL_NOT_FOUND,
        UNSUPPORTED_VISION,
        BAD_REQUEST,
        SERVER_ERROR,
        TIMEOUT,
        NETWORK_ERROR,
        INVALID_RESPONSE
    }

    private final ErrorCode errorCode;
    private final int httpStatus;
    private final String providerMessage;

    public AiProviderException(ErrorCode errorCode, int httpStatus, String providerMessage) {
        this(errorCode, httpStatus, providerMessage, null);
    }

    public AiProviderException(ErrorCode errorCode, int httpStatus, String providerMessage, Throwable cause) {
        super(buildMessage(errorCode, httpStatus, providerMessage), cause);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
        this.httpStatus = httpStatus;
        this.providerMessage = normalizeMessage(providerMessage);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public Optional<String> providerMessage() {
        return Optional.ofNullable(providerMessage);
    }

    public String i18nKey() {
        return "ai.error." + errorCode.name().toLowerCase(Locale.ROOT);
    }

    private static String normalizeMessage(String message) {
        if (message == null || message.isBlank()) {
            return null;
        }
        return message.trim();
    }

    private static String buildMessage(ErrorCode errorCode, int httpStatus, String providerMessage) {
        Objects.requireNonNull(errorCode, "errorCode must not be null");
        String normalized = normalizeMessage(providerMessage);
        StringBuilder sb = new StringBuilder(errorCode.name());
        if (httpStatus > 0) {
            sb.append(" (HTTP ").append(httpStatus).append(')');
        }
        if (normalized != null) {
            sb.append(": ").append(normalized);
        }
        return sb.toString();
    }
}
