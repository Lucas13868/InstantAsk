package io.github.instantask.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.service.OpenAiVisionModelFilter;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AiParsersAndSecurityTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void providerEndpointConfigEnforcesHttpsForRemoteHostsAndAllowsLoopbackHttp() {
        ProviderEndpointConfig openAi = ProviderEndpointConfig.openAiDefault();
        assertThat(openAi.providerId()).isEqualTo(ProviderId.OPENAI);
        assertThat(openAi.baseUri()).isEqualTo(URI.create("https://api.openai.com/v1"));
        assertThat(openAi.requiresApiKeyForModelList()).isTrue();
        assertThat(openAi.catalogTimeout()).isEqualTo(Duration.ofSeconds(20));
        assertThat(openAi.chatResponseHeaderTimeout()).isEqualTo(Duration.ofSeconds(30));
        assertThat(openAi.streamIdleTimeout()).isEqualTo(Duration.ofSeconds(60));
        assertThat(openAi.resolvePath("chat/completions"))
                .isEqualTo(URI.create("https://api.openai.com/v1/chat/completions"));
        assertThat(openAi.resolvePath("models"))
                .isEqualTo(URI.create("https://api.openai.com/v1/models"));

        ProviderEndpointConfig openRouter = ProviderEndpointConfig.openRouterDefault();
        assertThat(openRouter.providerId()).isEqualTo(ProviderId.OPENROUTER);
        assertThat(openRouter.baseUri()).isEqualTo(URI.create("https://openrouter.ai/api/v1"));
        assertThat(openRouter.requiresApiKeyForModelList()).isFalse();
        assertThat(openRouter.defaultHeaders())
                .containsEntry("HTTP-Referer", "https://github.com/Lucas13868/InstantAsk")
                .containsEntry("X-Title", "InstantAsk");

        ProviderEndpointConfig loopback = new ProviderEndpointConfig(
                ProviderId.OPENAI,
                URI.create("http://127.0.0.1:8080/v1/"),
                Map.of(),
                true,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                Duration.ofSeconds(15));
        assertThat(loopback.resolvePath("models"))
                .isEqualTo(URI.create("http://127.0.0.1:8080/v1/models"));

        assertThatThrownBy(() -> new ProviderEndpointConfig(
                ProviderId.OPENAI,
                URI.create("http://api.openai.com/v1"),
                Map.of(),
                true,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                Duration.ofSeconds(15)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HTTPS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:8080/v1", "http://127.0.0.1:9000/v1", "http://[::1]:9000/v1"})
    void providerEndpointConfigAcceptsLoopbackHttpHosts(String uri) {
        ProviderEndpointConfig config = new ProviderEndpointConfig(
                ProviderId.OPENROUTER,
                URI.create(uri),
                Map.of(),
                false,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                Duration.ofSeconds(3),
                Duration.ofSeconds(4));
        assertThat(config.baseUri().toString()).isEqualTo(uri);
    }

    @Test
    void sensitiveDataSanitizerRedactsApiKeysBearerTokensAndTruncatesLongMessages() {
        String raw = "Incorrect API key provided: sk-proj-abc123456789xyz-. Header was Bearer my-secret-token.\n"
                + "Custom key: my-raw-api-key-999";

        String sanitized = SensitiveDataSanitizer.sanitize(raw, "my-raw-api-key-999");

        assertThat(sanitized).doesNotContain("sk-proj-abc123456789xyz-");
        assertThat(sanitized).doesNotContain("my-secret-token");
        assertThat(sanitized).doesNotContain("my-raw-api-key-999");
        assertThat(sanitized).doesNotContain("\n");
        assertThat(sanitized).contains("[REDACTED]");

        String veryLong = "x".repeat(1200);
        String truncated = SensitiveDataSanitizer.sanitize(veryLong, null);
        assertThat(truncated.length()).isLessThanOrEqualTo(500);
    }

    @Test
    void httpErrorClassifierMapsStatusesVisionErrorsAndRedactsSecrets() {
        HttpErrorClassifier classifier = new HttpErrorClassifier(objectMapper);

        AiProviderException unauthorized = classifier.classify(
                401,
                "{\"error\":{\"message\":\"Invalid API key sk-live-secret999999\"}}",
                "sk-live-secret999999");
        assertThat(unauthorized.errorCode()).isEqualTo(AiProviderException.ErrorCode.UNAUTHORIZED);
        assertThat(unauthorized.httpStatus()).isEqualTo(401);
        assertThat(unauthorized.providerMessage().orElse("")).doesNotContain("sk-live-secret999999");

        AiProviderException payment = classifier.classify(
                402, "{\"error\":{\"message\":\"Insufficient credits\"}}", null);
        assertThat(payment.errorCode()).isEqualTo(AiProviderException.ErrorCode.PAYMENT_REQUIRED);

        AiProviderException rateLimited = classifier.classify(
                429, "{\"error\":{\"message\":\"Rate limit exceeded\"}}", null);
        assertThat(rateLimited.errorCode()).isEqualTo(AiProviderException.ErrorCode.RATE_LIMITED);

        AiProviderException visionUnsupported = classifier.classify(
                400,
                "{\"error\":{\"message\":\"No endpoints found that support image input\",\"code\":\"invalid_request\"}}",
                null);
        assertThat(visionUnsupported.errorCode()).isEqualTo(AiProviderException.ErrorCode.UNSUPPORTED_VISION);

        AiProviderException openAiVisionUnsupported = classifier.classify(
                400,
                "{\"error\":{\"message\":\"Invalid content type. image_url is only supported by certain models.\"}}",
                null);
        assertThat(openAiVisionUnsupported.errorCode()).isEqualTo(AiProviderException.ErrorCode.UNSUPPORTED_VISION);

        AiProviderException openRouterMetadataVisionError = classifier.classify(
                400,
                "{\"error\":{\"message\":\"Provider returned error\",\"metadata\":{\"raw\":\"Model does not support image input\"}}}",
                null);
        assertThat(openRouterMetadataVisionError.errorCode())
                .isEqualTo(AiProviderException.ErrorCode.UNSUPPORTED_VISION);

        AiProviderException forbidden = classifier.classify(
                403, "{\"error\":{\"message\":\"Forbidden\"}}", null);
        assertThat(forbidden.errorCode()).isEqualTo(AiProviderException.ErrorCode.UNAUTHORIZED);

        AiProviderException modelNotFound = classifier.classify(
                404,
                "{\"error\":{\"message\":\"The model `does-not-exist` does not exist\",\"code\":\"model_not_found\"}}",
                null);
        assertThat(modelNotFound.errorCode()).isEqualTo(AiProviderException.ErrorCode.MODEL_NOT_FOUND);

        AiProviderException badRequest = classifier.classify(
                400, "{\"error\":{\"message\":\"Malformed parameter\"}}", null);
        assertThat(badRequest.errorCode()).isEqualTo(AiProviderException.ErrorCode.BAD_REQUEST);

        AiProviderException serverError = classifier.classify(
                502, "<html><body>502 Bad Gateway</body></html>", null);
        assertThat(serverError.errorCode()).isEqualTo(AiProviderException.ErrorCode.SERVER_ERROR);
        assertThat(serverError.providerMessage()).isPresent();
    }

    @Test
    void httpErrorClassifierAvoidsFalsePositivesWhenModelNameContainsVisionOrMultimodal() {
        HttpErrorClassifier classifier = new HttpErrorClassifier(objectMapper);

        AiProviderException missingVisionModel = classifier.classify(
                404,
                "{\"error\":{\"message\":\"The model `gpt-4-vision-preview` does not exist\",\"code\":\"model_not_found\"}}",
                null);
        assertThat(missingVisionModel.errorCode()).isEqualTo(AiProviderException.ErrorCode.MODEL_NOT_FOUND);

        AiProviderException badParamOnVisionModel = classifier.classify(
                400,
                "{\"error\":{\"message\":\"Invalid parameter for model gpt-4-vision-preview\"}}",
                null);
        assertThat(badParamOnVisionModel.errorCode()).isEqualTo(AiProviderException.ErrorCode.BAD_REQUEST);

        AiProviderException contextOverflowOnMultimodalModel = classifier.classify(
                400,
                "{\"error\":{\"message\":\"Maximum context length exceeded for multimodal-pro\"}}",
                null);
        assertThat(contextOverflowOnMultimodalModel.errorCode()).isEqualTo(AiProviderException.ErrorCode.BAD_REQUEST);

        AiProviderException explicitVisionRejection = classifier.classify(
                400,
                "{\"error\":{\"message\":\"This model does not support vision capabilities\"}}",
                null);
        assertThat(explicitVisionRejection.errorCode()).isEqualTo(AiProviderException.ErrorCode.UNSUPPORTED_VISION);

        AiProviderException openRouterNoImageEndpoint404 = classifier.classify(
                404,
                "{\"error\":{\"message\":\"No endpoints found that support image input\"}}",
                null);
        assertThat(openRouterNoImageEndpoint404.errorCode()).isEqualTo(AiProviderException.ErrorCode.UNSUPPORTED_VISION);
    }

    @Test
    void openAiModelListParserFiltersVisionAliasesAndRejectsMalformedJson() {
        OpenAiModelListParser parser = new OpenAiModelListParser(objectMapper, new OpenAiVisionModelFilter());

        String json = """
                {
                  "object": "list",
                  "data": [
                    {"id": "gpt-4o", "created": 1715367049, "owned_by": "system"},
                    {"id": "gpt-4o-2024-08-06", "created": 1722814719, "owned_by": "system"},
                    {"id": "whisper-1", "created": 1730000000, "owned_by": "openai-internal"},
                    {"id": "gpt-4.1", "created": 1744600000, "owned_by": "system"},
                    {"id": "gpt-4-turbo", "created": 0, "owned_by": "system"}
                  ]
                }
                """;

        List<AiModelInfo> models = parser.parse(json);

        assertThat(models).extracting(AiModelInfo::id)
                .containsExactly("gpt-4.1", "gpt-4o", "gpt-4-turbo");
        assertThat(models.getFirst().providerId()).isEqualTo(ProviderId.OPENAI);
        assertThat(models.getFirst().createdAtOptional()).contains(Instant.ofEpochSecond(1744600000L));
        assertThat(models.getLast().createdAtOptional()).isEmpty();

        assertThatThrownBy(() -> parser.parse("{not-json"))
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(AiProviderException.ErrorCode.INVALID_RESPONSE);

        assertThatThrownBy(() -> parser.parse("{\"unexpected\": []}"))
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(AiProviderException.ErrorCode.INVALID_RESPONSE);
    }

    @Test
    void openRouterModelListParserFiltersImageInputModelsAndSupportsModalityFallback() {
        OpenRouterModelListParser parser = new OpenRouterModelListParser(objectMapper);

        String json = """
                {
                  "data": [
                    {
                      "id": "openai/gpt-4o",
                      "name": "OpenAI: GPT-4o",
                      "created": 1715367049,
                      "architecture": {
                        "modality": "text+image->text",
                        "input_modalities": ["text", "image"]
                      }
                    },
                    {
                      "id": "meta-llama/llama-3.3-70b-instruct",
                      "name": "Meta: Llama 3.3 70B",
                      "architecture": {
                        "modality": "text->text",
                        "input_modalities": ["text"]
                      }
                    },
                    {
                      "id": "black-forest-labs/flux-pro",
                      "name": "FLUX Pro",
                      "architecture": {
                        "modality": "text->image"
                      }
                    },
                    {
                      "id": "anthropic/claude-3.7-sonnet",
                      "name": "Anthropic: Claude 3.7 Sonnet",
                      "architecture": {
                        "modality": "text+image->text"
                      }
                    },
                    {
                      "id": "google/gemini-2.5-pro",
                      "name": "   ",
                      "architecture": {
                        "input_modalities": ["TEXT", "IMAGE"]
                      }
                    },
                    {
                      "id": "OPENAI/GPT-4O",
                      "name": "Duplicate GPT-4o",
                      "architecture": {
                        "input_modalities": ["text", "image"]
                      }
                    },
                    {
                      "id": "contradictory/text-only",
                      "name": "Contradictory",
                      "architecture": {
                        "modality": "text+image->text",
                        "input_modalities": ["text"]
                      }
                    },
                    {
                      "id": "missing-arch/model",
                      "name": "No Architecture",
                      "architecture": null
                    }
                  ]
                }
                """;

        List<AiModelInfo> models = parser.parse(json);

        assertThat(models).extracting(AiModelInfo::id)
                .containsExactly("anthropic/claude-3.7-sonnet", "google/gemini-2.5-pro", "openai/gpt-4o");
        assertThat(models).extracting(AiModelInfo::displayName)
                .containsExactly("Anthropic: Claude 3.7 Sonnet", "google/gemini-2.5-pro", "OpenAI: GPT-4o");
        assertThat(models).allMatch(m -> m.providerId() == ProviderId.OPENROUTER);

        assertThatThrownBy(() -> parser.parse("{\"data\": \"not-an-array\"}"))
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(AiProviderException.ErrorCode.INVALID_RESPONSE);
    }
}
