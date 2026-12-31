package io.github.instantask.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ProviderId;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OpenAiVisionModelFilterTest {

    private final OpenAiVisionModelFilter filter = new OpenAiVisionModelFilter();

    @ParameterizedTest
    @ValueSource(strings = {
            "gpt-4o",
            "gpt-4o-mini",
            "chatgpt-4o-latest",
            "gpt-4.1",
            "gpt-4.1-mini",
            "gpt-4.1-nano",
            "gpt-4.5-preview",
            "gpt-5",
            "gpt-5-mini",
            "gpt-5-nano",
            "gpt-4-turbo",
            "gpt-4-vision-preview",
            "o1",
            "o1-pro",
            "o3",
            "o3-pro",
            "o4-mini",
            "  GPT-4O  ",
            "gpt-6"
    })
    void acceptsPrimaryVisionCapableChatAliases(String modelId) {
        assertThat(filter.isSupportedVisionChatModel(modelId)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "gpt-4o-2024-05-13",
            "gpt-4o-2024-08-06",
            "gpt-4o-2024-11-20",
            "gpt-4o-mini-2024-07-18",
            "gpt-4.1-2025-04-14",
            "gpt-4.1-mini-2025-04-14",
            "o3-2025-04-16",
            "o4-mini-2025-04-16",
            "gpt-4-turbo-2024-04-09",
            "gpt-4-0613",
            "gpt-4-1106-preview",
            "gpt-4-1106-vision-preview",
            "gpt-4-0125-preview"
    })
    void rejectsDatedSnapshotsInDefaultList(String modelId) {
        assertThat(filter.isSupportedVisionChatModel(modelId)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "gpt-4",
            "gpt-4-32k",
            "gpt-4-turbo-preview",
            "whisper-1",
            "tts-1",
            "tts-1-hd",
            "dall-e-2",
            "dall-e-3",
            "gpt-image-1",
            "gpt-image-1-mini",
            "text-embedding-3-small",
            "text-embedding-3-large",
            "omni-moderation-latest",
            "text-moderation-stable",
            "gpt-4o-realtime-preview",
            "gpt-4o-audio-preview",
            "gpt-4o-mini-audio-preview",
            "gpt-4o-transcribe",
            "gpt-4o-mini-transcribe",
            "gpt-4o-mini-tts",
            "gpt-4o-search-preview",
            "o3-deep-research",
            "codex-mini-latest",
            "gpt-5-codex",
            "gpt-3.5-turbo",
            "gpt-3.5-turbo-instruct",
            "o1-mini",
            "o1-preview",
            "o3-mini",
            "babbage-002",
            "davinci-002",
            "sora-1",
            "computer-use-preview",
            "ft:gpt-4o:my-org::abc123",
            "",
            "   "
    })
    void rejectsNonVisionSpecializedLegacyAndFineTunedModels(String modelId) {
        assertThat(filter.isSupportedVisionChatModel(modelId)).isFalse();
    }

    @Test
    void rejectsNullModelId() {
        assertThat(filter.isSupportedVisionChatModel(null)).isFalse();
    }

    @Test
    void filterAndSortDeduplicatesAndOrdersByCreatedDescendingNullsLastThenIdAscending() {
        List<AiModelInfo> candidates = List.of(
                new AiModelInfo("whisper-1", null, ProviderId.OPENAI, Instant.ofEpochSecond(1_750_000_000L)),
                new AiModelInfo("gpt-4o-2024-08-06", null, ProviderId.OPENAI, Instant.ofEpochSecond(1_740_000_000L)),
                new AiModelInfo("gpt-4o", null, ProviderId.OPENAI, Instant.ofEpochSecond(1_715_000_000L)),
                new AiModelInfo("GPT-4O", null, ProviderId.OPENAI, Instant.ofEpochSecond(1_720_000_000L)),
                new AiModelInfo("o4-mini", null, ProviderId.OPENAI, Instant.ofEpochSecond(1_744_000_000L)),
                new AiModelInfo("gpt-4.1", null, ProviderId.OPENAI, Instant.ofEpochSecond(1_744_000_000L)),
                new AiModelInfo("gpt-4-turbo", null, ProviderId.OPENAI, null)
        );

        List<AiModelInfo> result = filter.filterAndSort(candidates);

        assertThat(result).extracting(AiModelInfo::id)
                .containsExactly("gpt-4.1", "o4-mini", "GPT-4O", "gpt-4-turbo");
        assertThat(result.get(2).createdAtOptional())
                .contains(Instant.ofEpochSecond(1_720_000_000L));
    }
}
