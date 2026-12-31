package io.github.instantask.infrastructure.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class OpenRouterModelListParser implements ModelListParser {

    private static final Comparator<AiModelInfo> ORDERING = Comparator
            .comparing(AiModelInfo::displayName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(AiModelInfo::id, String.CASE_INSENSITIVE_ORDER);

    private final ObjectMapper objectMapper;

    public OpenRouterModelListParser(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public List<AiModelInfo> parse(String jsonBody) {
        if (jsonBody == null || jsonBody.isBlank()) {
            throw new AiProviderException(ErrorCode.INVALID_RESPONSE, 0, "Empty OpenRouter models response");
        }
        try {
            JsonNode root = objectMapper.readTree(jsonBody);
            JsonNode dataNode = root.path("data");
            if (!dataNode.isArray()) {
                throw new AiProviderException(
                        ErrorCode.INVALID_RESPONSE, 0, "OpenRouter models response missing 'data' array");
            }
            Map<String, AiModelInfo> deduplicated = new LinkedHashMap<>();
            for (JsonNode entry : dataNode) {
                if (!supportsImageInput(entry.path("architecture"))) {
                    continue;
                }
                String id = entry.path("id").asText("");
                if (id.isBlank()) {
                    continue;
                }
                String name = entry.path("name").asText("");
                long createdEpoch = entry.path("created").asLong(0L);
                Instant createdAt = createdEpoch > 0L ? Instant.ofEpochSecond(createdEpoch) : null;
                AiModelInfo model = new AiModelInfo(id, name, ProviderId.OPENROUTER, createdAt);
                deduplicated.putIfAbsent(model.id().toLowerCase(Locale.ROOT), model);
            }
            return deduplicated.values().stream()
                    .sorted(ORDERING)
                    .toList();
        } catch (AiProviderException e) {
            throw e;
        } catch (Exception e) {
            throw new AiProviderException(
                    ErrorCode.INVALID_RESPONSE, 0, "Failed to parse OpenRouter models response", e);
        }
    }

    private static boolean supportsImageInput(JsonNode architecture) {
        if (architecture == null || !architecture.isObject()) {
            return false;
        }
        JsonNode inputModalities = architecture.path("input_modalities");
        if (inputModalities.isArray() && !inputModalities.isEmpty()) {
            for (JsonNode modality : inputModalities) {
                if ("image".equalsIgnoreCase(modality.asText("").trim())) {
                    return true;
                }
            }
            return false;
        }
        String modalityText = architecture.path("modality").asText("");
        if (modalityText.isBlank()) {
            return false;
        }
        int arrowIndex = modalityText.indexOf("->");
        String inputSide = arrowIndex >= 0 ? modalityText.substring(0, arrowIndex) : modalityText;
        return inputSide.toLowerCase(Locale.ROOT).contains("image");
    }
}
