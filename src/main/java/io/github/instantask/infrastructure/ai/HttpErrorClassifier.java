package io.github.instantask.infrastructure.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import java.util.Locale;
import java.util.Objects;

public final class HttpErrorClassifier {

    private final ObjectMapper objectMapper;

    public HttpErrorClassifier(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public AiProviderException classify(int httpStatus, String responseBody, String apiKey) {
        ErrorDetails details = extractErrorDetails(responseBody, apiKey);
        ErrorCode code = mapErrorCode(httpStatus, details);
        return new AiProviderException(code, httpStatus, details.message());
    }

    public AiProviderException classifyErrorNode(JsonNode errorNode, String apiKey) {
        if (errorNode == null || errorNode.isNull()) {
            return new AiProviderException(ErrorCode.INVALID_RESPONSE, 0, "Empty error object in SSE stream");
        }
        int status = errorNode.path("code").isInt() ? errorNode.path("code").asInt() : 0;
        String rawMessage = errorNode.path("message").asText(errorNode.toString());
        String errorType = errorNode.path("type").asText("");
        String errorCode = errorNode.path("code").isTextual() ? errorNode.path("code").asText("") : "";
        String sanitizedMessage = SensitiveDataSanitizer.sanitize(rawMessage, apiKey);
        String metadataRaw = SensitiveDataSanitizer.sanitize(
                errorNode.path("metadata").path("raw").asText(""), apiKey);
        ErrorDetails details = new ErrorDetails(sanitizedMessage, errorCode, errorType, metadataRaw);
        ErrorCode mapped = status > 0 ? mapErrorCode(status, details) : inferFromDetails(details);
        return new AiProviderException(mapped, status, sanitizedMessage);
    }

    private ErrorDetails extractErrorDetails(String responseBody, String apiKey) {
        if (responseBody == null || responseBody.isBlank()) {
            return new ErrorDetails("", "", "", "");
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode errorNode = root.path("error");
            if (errorNode.isObject()) {
                String message = SensitiveDataSanitizer.sanitize(
                        errorNode.path("message").asText(responseBody), apiKey);
                String code = errorNode.path("code").isMissingNode() || errorNode.path("code").isNull()
                        ? ""
                        : errorNode.path("code").asText("");
                String type = errorNode.path("type").asText("");
                String metadataRaw = SensitiveDataSanitizer.sanitize(
                        errorNode.path("metadata").path("raw").asText(""), apiKey);
                return new ErrorDetails(message, code, type, metadataRaw);
            }
            if (root.has("message") && root.path("message").isTextual()) {
                return new ErrorDetails(
                        SensitiveDataSanitizer.sanitize(root.path("message").asText(), apiKey), "", "", "");
            }
        } catch (Exception ignored) {
            // Non-JSON error bodies (e.g. HTML gateway errors) fall back to sanitized plain text.
        }
        return new ErrorDetails(SensitiveDataSanitizer.sanitize(responseBody, apiKey), "", "", "");
    }

    private static ErrorCode mapErrorCode(int httpStatus, ErrorDetails details) {
        if (httpStatus == 401 || httpStatus == 403) {
            return ErrorCode.UNAUTHORIZED;
        }
        if (httpStatus == 402) {
            return ErrorCode.PAYMENT_REQUIRED;
        }
        if (httpStatus == 429) {
            return ErrorCode.RATE_LIMITED;
        }
        if (httpStatus == 400 || httpStatus == 404 || httpStatus == 422) {
            if ("model_not_found".equalsIgnoreCase(details.code())) {
                return ErrorCode.MODEL_NOT_FOUND;
            }
            if (looksLikeUnsupportedVision(details)) {
                return ErrorCode.UNSUPPORTED_VISION;
            }
            if (httpStatus == 404) {
                return ErrorCode.MODEL_NOT_FOUND;
            }
            return ErrorCode.BAD_REQUEST;
        }
        if (httpStatus >= 500 && httpStatus <= 599) {
            return ErrorCode.SERVER_ERROR;
        }
        return ErrorCode.INVALID_RESPONSE;
    }

    private static ErrorCode inferFromDetails(ErrorDetails details) {
        String combined = (details.code() + " " + details.type() + " " + details.message()).toLowerCase(Locale.ROOT);
        if (combined.contains("model_not_found")) {
            return ErrorCode.MODEL_NOT_FOUND;
        }
        if (looksLikeUnsupportedVision(details)) {
            return ErrorCode.UNSUPPORTED_VISION;
        }
        if (combined.contains("rate_limit") || combined.contains("rate limit") || combined.contains("too many requests")) {
            return ErrorCode.RATE_LIMITED;
        }
        if (combined.contains("invalid_api_key") || combined.contains("unauthorized") || combined.contains("authentication")) {
            return ErrorCode.UNAUTHORIZED;
        }
        if (combined.contains("insufficient") && combined.contains("credit")) {
            return ErrorCode.PAYMENT_REQUIRED;
        }
        return ErrorCode.INVALID_RESPONSE;
    }

    private static boolean looksLikeUnsupportedVision(ErrorDetails details) {
        String combined = (details.code() + " " + details.type() + " " + details.message()
                + " " + details.metadataRaw()).toLowerCase(Locale.ROOT);
        if (combined.contains("image_url")
                || combined.contains("image input")
                || combined.contains("support image")) {
            return true;
        }
        boolean mentionsVisualModality = combined.contains("image")
                || combined.contains("vision")
                || combined.contains("multimodal");
        return mentionsVisualModality && hasIncompatibilityPhrase(combined);
    }

    private static boolean hasIncompatibilityPhrase(String lowerText) {
        return lowerText.contains("not support")
                || lowerText.contains("unsupported")
                || lowerText.contains("does not accept")
                || lowerText.contains("cannot read")
                || lowerText.contains("not enabled")
                || lowerText.contains("not available")
                || lowerText.contains("only supported")
                || lowerText.contains("not allowed")
                || lowerText.contains("no endpoints");
    }

    private record ErrorDetails(String message, String code, String type, String metadataRaw) {
    }
}
