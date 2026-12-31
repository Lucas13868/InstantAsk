package io.github.instantask.infrastructure.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import io.github.instantask.domain.service.OpenAiVisionModelFilter;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class OpenAiModelListParser implements ModelListParser {

    private final ObjectMapper objectMapper;
    private final OpenAiVisionModelFilter filter;

    public OpenAiModelListParser(ObjectMapper objectMapper, OpenAiVisionModelFilter filter) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.filter = Objects.requireNonNull(filter, "filter must not be null");
    }

    @Override
    public List<AiModelInfo> parse(String jsonBody) {
        if (jsonBody == null || jsonBody.isBlank()) {
            throw new AiProviderException(ErrorCode.INVALID_RESPONSE, 0, "Empty OpenAI models response");
        }
        try {
            JsonNode root = objectMapper.readTree(jsonBody);
            JsonNode dataNode = root.path("data");
            if (!dataNode.isArray()) {
                throw new AiProviderException(
                        ErrorCode.INVALID_RESPONSE, 0, "OpenAI models response missing 'data' array");
            }
            List<AiModelInfo> candidates = new ArrayList<>();
            for (JsonNode entry : dataNode) {
                String id = entry.path("id").asText("");
                if (id.isBlank()) {
                    continue;
                }
                long createdEpoch = entry.path("created").asLong(0L);
                Instant createdAt = createdEpoch > 0L ? Instant.ofEpochSecond(createdEpoch) : null;
                candidates.add(new AiModelInfo(id, id, ProviderId.OPENAI, createdAt));
            }
            return filter.filterAndSort(candidates);
        } catch (AiProviderException e) {
            throw e;
        } catch (Exception e) {
            throw new AiProviderException(
                    ErrorCode.INVALID_RESPONSE, 0, "Failed to parse OpenAI models response", e);
        }
    }
}
