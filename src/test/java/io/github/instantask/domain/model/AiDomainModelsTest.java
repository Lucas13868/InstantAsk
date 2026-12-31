package io.github.instantask.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.port.AiProviderException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class AiDomainModelsTest {

    @Test
    void chatRoleExposesApiValues() {
        assertThat(ChatRole.USER.apiValue()).isEqualTo("user");
        assertThat(ChatRole.ASSISTANT.apiValue()).isEqualTo("assistant");
    }

    @Test
    void imageAttachmentCopiesBytesDefensivelyAndGeneratesDataUriWithoutLeakingInToString() {
        byte[] rawBytes = "fake-jpeg-binary-payload-12345".getBytes(StandardCharsets.UTF_8);
        String expectedBase64 = Base64.getEncoder().encodeToString(rawBytes);

        ImageAttachment attachment = new ImageAttachment(rawBytes, "  IMAGE/JPEG  ");
        rawBytes[0] = 'X';

        assertThat(attachment.mediaType()).isEqualTo("image/jpeg");
        assertThat(attachment.data()).isEqualTo("fake-jpeg-binary-payload-12345".getBytes(StandardCharsets.UTF_8));
        assertThat(attachment.toDataUri()).isEqualTo("data:image/jpeg;base64," + expectedBase64);

        byte[] leakedRef = attachment.data();
        leakedRef[0] = 'Z';
        assertThat(attachment.data()[0]).isEqualTo((byte) 'f');

        ImageAttachment equalCopy = new ImageAttachment(
                "fake-jpeg-binary-payload-12345".getBytes(StandardCharsets.UTF_8), "image/jpeg");
        assertThat(attachment).isEqualTo(equalCopy);
        assertThat(attachment.hashCode()).isEqualTo(equalCopy.hashCode());

        String text = attachment.toString();
        assertThat(text).contains("image/jpeg").contains("30");
        assertThat(text).doesNotContain(expectedBase64);
        assertThat(text).doesNotContain("fake-jpeg-binary-payload");
    }

    @ParameterizedTest
    @ValueSource(strings = {"image/jpeg", "image/png", "image/webp"})
    void imageAttachmentAcceptsSupportedMediaTypes(String mediaType) {
        ImageAttachment attachment = new ImageAttachment(new byte[] {1, 2, 3}, mediaType);
        assertThat(attachment.mediaType()).isEqualTo(mediaType);
    }

    @Test
    void imageAttachmentRejectsInvalidDataOrMediaType() {
        assertThatThrownBy(() -> new ImageAttachment(null, "image/jpeg"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ImageAttachment(new byte[0], "image/jpeg"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ImageAttachment(new byte[] {1}, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ImageAttachment(new byte[] {1}, "   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ImageAttachment(new byte[] {1}, "image/svg+xml"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ImageAttachment(new byte[] {1}, "text/plain"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void chatMessageSupportsTextAndUserImagesButRejectsAssistantImages() {
        ImageAttachment image = new ImageAttachment(new byte[] {10, 20}, "image/png");

        ChatMessage userText = ChatMessage.user("  Explain this code  ");
        assertThat(userText.role()).isEqualTo(ChatRole.USER);
        assertThat(userText.text()).isEqualTo("Explain this code");
        assertThat(userText.imageOptional()).isEmpty();

        ChatMessage userWithImage = ChatMessage.userWithImage("Analyze screenshot", image);
        assertThat(userWithImage.role()).isEqualTo(ChatRole.USER);
        assertThat(userWithImage.imageOptional()).contains(image);

        ChatMessage assistant = ChatMessage.assistant("Here is the explanation.");
        assertThat(assistant.role()).isEqualTo(ChatRole.ASSISTANT);
        assertThat(assistant.imageOptional()).isEmpty();

        assertThatThrownBy(() -> new ChatMessage(ChatRole.ASSISTANT, "Hi", image))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChatMessage.user("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChatMessage.userWithImage("Hi", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void chatRequestValidatesConversationShapeAndRedactsApiKeyInToString() {
        ImageAttachment image = new ImageAttachment(new byte[] {1, 2, 3}, "image/jpeg");
        List<ChatMessage> mutableMessages = new ArrayList<>();
        mutableMessages.add(ChatMessage.userWithImage("Explain this", image));
        mutableMessages.add(ChatMessage.assistant("It sorts an array."));
        mutableMessages.add(ChatMessage.user("What is its time complexity?"));

        ChatRequest request = new ChatRequest(
                "  sk-secret-value-987654321  ",
                "  gpt-4o  ",
                "  Be direct and technical.  ",
                mutableMessages);
        mutableMessages.clear();

        assertThat(request.apiKey()).isEqualTo("sk-secret-value-987654321");
        assertThat(request.modelId()).isEqualTo("gpt-4o");
        assertThat(request.systemPrompt()).isEqualTo("Be direct and technical.");
        assertThat(request.messages()).hasSize(3);
        assertThat(request.toString()).contains("[REDACTED]");
        assertThat(request.toString()).doesNotContain("sk-secret-value-987654321");

        ChatRequest withoutSystem = new ChatRequest(
                "sk-key", "gpt-4o", null, List.of(ChatMessage.user("Hi")));
        assertThat(withoutSystem.systemPrompt()).isEmpty();

        List<ChatMessage> withNullElement = new ArrayList<>();
        withNullElement.add(ChatMessage.user("Hi"));
        withNullElement.add(null);
        assertThatThrownBy(() -> new ChatRequest("sk-key", "gpt-4o", "", withNullElement))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> new ChatRequest("  ", "gpt-4o", "", List.of(ChatMessage.user("Hi"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChatRequest("sk-key", "  ", "", List.of(ChatMessage.user("Hi"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChatRequest("sk-key", "gpt-4o", "", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChatRequest(
                "sk-key", "gpt-4o", "", List.of(ChatMessage.assistant("First"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChatRequest(
                "sk-key",
                "gpt-4o",
                "",
                List.of(ChatMessage.user("Question"), ChatMessage.assistant("Answer"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aiModelInfoNormalizesFieldsAndFallsBackDisplayNameToId() {
        Instant created = Instant.parse("2025-05-01T12:00:00Z");
        AiModelInfo openAiModel = new AiModelInfo("  gpt-4o  ", null, ProviderId.OPENAI, created);
        assertThat(openAiModel.id()).isEqualTo("gpt-4o");
        assertThat(openAiModel.displayName()).isEqualTo("gpt-4o");
        assertThat(openAiModel.createdAtOptional()).contains(created);

        AiModelInfo openRouterModel = new AiModelInfo(
                "anthropic/claude-3.7-sonnet", "  Anthropic: Claude 3.7 Sonnet  ", ProviderId.OPENROUTER, null);
        assertThat(openRouterModel.displayName()).isEqualTo("Anthropic: Claude 3.7 Sonnet");
        assertThat(openRouterModel.createdAtOptional()).isEmpty();

        assertThatThrownBy(() -> new AiModelInfo("   ", "Name", ProviderId.OPENAI, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AiModelInfo("gpt-4o", "Name", null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void streamEventPreservesWhitespaceDeltasAndSupportsExhaustiveSwitch() {
        StreamEvent spaceDelta = new StreamEvent.Delta(" ");
        StreamEvent newlineDelta = new StreamEvent.Delta("\n\n");
        StreamEvent completed = new StreamEvent.Completed("stop");
        StreamEvent completedWithoutReason = new StreamEvent.Completed("   ");
        StreamEvent cancelled = new StreamEvent.Cancelled();
        StreamEvent failed = new StreamEvent.Failed(
                new AiProviderException(AiProviderException.ErrorCode.RATE_LIMITED, 429, "Too many requests"));

        assertThat(((StreamEvent.Delta) spaceDelta).text()).isEqualTo(" ");
        assertThat(((StreamEvent.Delta) newlineDelta).text()).isEqualTo("\n\n");
        assertThat(((StreamEvent.Completed) completed).finishReasonOptional()).contains("stop");
        assertThat(((StreamEvent.Completed) completedWithoutReason).finishReasonOptional()).isEmpty();

        assertThat(describe(spaceDelta)).isEqualTo("delta: ");
        assertThat(describe(completed)).isEqualTo("completed:stop");
        assertThat(describe(cancelled)).isEqualTo("cancelled");
        assertThat(describe(failed)).isEqualTo("failed:RATE_LIMITED");

        assertThatThrownBy(() -> new StreamEvent.Delta(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StreamEvent.Delta(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StreamEvent.Failed(null))
                .isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @EnumSource(AiProviderException.ErrorCode.class)
    void aiProviderExceptionExposesConsistentI18nKey(AiProviderException.ErrorCode errorCode) {
        AiProviderException exception = new AiProviderException(errorCode, 429, "  details  ");
        assertThat(exception.errorCode()).isEqualTo(errorCode);
        assertThat(exception.httpStatus()).isEqualTo(429);
        assertThat(exception.i18nKey()).isEqualTo("ai.error." + errorCode.name().toLowerCase());
        assertThat(exception.providerMessage()).contains("details");

        AiProviderException withoutDetails = new AiProviderException(errorCode, 0, "   ");
        assertThat(withoutDetails.providerMessage()).isEmpty();
    }

    private static String describe(StreamEvent event) {
        return switch (event) {
            case StreamEvent.Delta(String text) -> "delta:" + text;
            case StreamEvent.Completed completed ->
                    "completed:" + completed.finishReasonOptional().orElse("none");
            case StreamEvent.Cancelled() -> "cancelled";
            case StreamEvent.Failed(AiProviderException error) -> "failed:" + error.errorCode().name();
        };
    }
}
