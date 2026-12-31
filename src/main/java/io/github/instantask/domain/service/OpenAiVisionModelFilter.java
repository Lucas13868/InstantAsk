package io.github.instantask.domain.service;

import io.github.instantask.domain.model.AiModelInfo;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public final class OpenAiVisionModelFilter {

    private static final Pattern ISO_DATED_SNAPSHOT = Pattern.compile(".*-\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern LEGACY_DATED_SNAPSHOT =
            Pattern.compile(".*-(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])(-.*)?$");
    private static final Pattern GPT_NEXT_GEN_PATTERN = Pattern.compile("^gpt-([5-9]|\\d{2,})(\\.\\d+)?(-.*)?$");

    private static final List<String> EXCLUDED_TOKENS = List.of(
            "whisper",
            "tts",
            "dall-e",
            "gpt-image",
            "-image",
            "image-",
            "embedding",
            "moderation",
            "realtime",
            "audio",
            "transcribe",
            "search",
            "deep-research",
            "codex",
            "instruct",
            "sora",
            "computer-use",
            "babbage",
            "davinci",
            "curie",
            "ada",
            "gpt-3.5",
            "gpt-4-turbo-preview",
            "o1-mini",
            "o1-preview",
            "o3-mini"
    );

    private static final Comparator<AiModelInfo> ORDERING = Comparator
            .comparing(AiModelInfo::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(AiModelInfo::id, String.CASE_INSENSITIVE_ORDER);

    public boolean isSupportedVisionChatModel(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return false;
        }
        String normalized = modelId.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("ft:")) {
            return false;
        }
        if (ISO_DATED_SNAPSHOT.matcher(normalized).matches()
                || LEGACY_DATED_SNAPSHOT.matcher(normalized).matches()) {
            return false;
        }
        for (String excluded : EXCLUDED_TOKENS) {
            if (normalized.contains(excluded)) {
                return false;
            }
        }
        return matchesAllowedFamily(normalized);
    }

    public List<AiModelInfo> filterAndSort(List<AiModelInfo> candidates) {
        Objects.requireNonNull(candidates, "candidates must not be null");
        Map<String, AiModelInfo> deduplicated = new LinkedHashMap<>();
        for (AiModelInfo model : candidates) {
            if (model == null || !isSupportedVisionChatModel(model.id())) {
                continue;
            }
            String key = model.id().toLowerCase(Locale.ROOT);
            deduplicated.merge(key, model, OpenAiVisionModelFilter::preferNewer);
        }
        return deduplicated.values().stream()
                .sorted(ORDERING)
                .toList();
    }

    private static boolean matchesAllowedFamily(String id) {
        return matchesPrefixOrExact(id, "gpt-4o")
                || matchesPrefixOrExact(id, "chatgpt-4o")
                || matchesPrefixOrExact(id, "gpt-4-turbo")
                || matchesPrefixOrExact(id, "gpt-4-vision")
                || matchesPrefixOrExact(id, "gpt-4.1")
                || matchesPrefixOrExact(id, "gpt-4.5")
                || GPT_NEXT_GEN_PATTERN.matcher(id).matches()
                || matchesPrefixOrExact(id, "o1")
                || matchesPrefixOrExact(id, "o3")
                || matchesPrefixOrExact(id, "o4");
    }

    private static boolean matchesPrefixOrExact(String id, String family) {
        return id.equals(family) || id.startsWith(family + "-");
    }

    private static AiModelInfo preferNewer(AiModelInfo existing, AiModelInfo candidate) {
        Instant existingCreated = existing.createdAt();
        Instant candidateCreated = candidate.createdAt();
        if (existingCreated == null) {
            return candidateCreated != null ? candidate : existing;
        }
        if (candidateCreated == null) {
            return existing;
        }
        return candidateCreated.isAfter(existingCreated) ? candidate : existing;
    }
}
