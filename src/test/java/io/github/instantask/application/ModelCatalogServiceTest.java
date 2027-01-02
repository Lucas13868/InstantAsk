package io.github.instantask.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ChatRequest;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.AiProvider;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import io.github.instantask.domain.port.SecretStore;
import io.github.instantask.domain.port.StreamHandle;
import io.github.instantask.domain.port.StreamListener;
import io.github.instantask.domain.service.OpenAiVisionModelFilter;
import io.github.instantask.infrastructure.ai.LocalAiMockServer;
import io.github.instantask.infrastructure.ai.OpenAiCompatibleProvider;
import io.github.instantask.infrastructure.ai.OpenAiModelListParser;
import io.github.instantask.infrastructure.ai.OpenRouterModelListParser;
import io.github.instantask.infrastructure.ai.ProviderEndpointConfig;
import io.github.instantask.infrastructure.persistence.SqliteDatabase;
import io.github.instantask.infrastructure.win32.DataProtector;
import io.github.instantask.infrastructure.win32.DpapiSecretStore;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ModelCatalogServiceTest {

    @Test
    void cachesModelsPerProviderAndPreservesPreviousCacheWhenRefreshFails() throws Exception {
        InMemorySecretStore secretStore = new InMemorySecretStore();
        secretStore.saveApiKey(ProviderId.OPENAI, "sk-openai-key");

        StubAiProvider openAi = new StubAiProvider(ProviderId.OPENAI, true);
        AiModelInfo v1 = new AiModelInfo("gpt-4o", "gpt-4o", ProviderId.OPENAI, Instant.ofEpochSecond(1_715_000_000L));
        AiModelInfo v2 = new AiModelInfo("gpt-4.1", "gpt-4.1", ProviderId.OPENAI, Instant.ofEpochSecond(1_744_000_000L));
        openAi.nextResult = CompletableFuture.completedFuture(List.of(v1));

        ModelCatalogService service = new ModelCatalogService(Map.of(ProviderId.OPENAI, openAi), secretStore);

        assertThat(service.getCachedModels(ProviderId.OPENAI)).isEmpty();

        List<AiModelInfo> first = service.getModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS);
        assertThat(first).containsExactly(v1);
        assertThat(openAi.callCount.get()).isEqualTo(1);
        assertThat(openAi.lastApiKey.get()).isEqualTo("sk-openai-key");

        // Second getModels hits cache without calling provider
        List<AiModelInfo> cached = service.getModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS);
        assertThat(cached).containsExactly(v1);
        assertThat(openAi.callCount.get()).isEqualTo(1);
        assertThat(service.getCachedModels(ProviderId.OPENAI)).contains(List.of(v1));

        // Failing refresh must NOT wipe out valid cache
        openAi.nextResult = CompletableFuture.failedFuture(
                new AiProviderException(ErrorCode.NETWORK_ERROR, 0, "Offline"));
        assertThatThrownBy(() -> service.refreshModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(ErrorCode.NETWORK_ERROR);
        assertThat(service.getCachedModels(ProviderId.OPENAI)).contains(List.of(v1));

        // Successful refresh updates cache
        openAi.nextResult = CompletableFuture.completedFuture(List.of(v2, v1));
        List<AiModelInfo> refreshed = service.refreshModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS);
        assertThat(refreshed).containsExactly(v2, v1);
        assertThat(service.getCachedModels(ProviderId.OPENAI)).contains(List.of(v2, v1));

        // Invalidate clears cache and triggers fresh fetch on next getModels
        service.invalidate(ProviderId.OPENAI);
        assertThat(service.getCachedModels(ProviderId.OPENAI)).isEmpty();
        service.getModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS);
        assertThat(openAi.callCount.get()).isEqualTo(4);
    }

    @Test
    void enforcesMissingApiKeyForOpenAiButAllowsPublicCatalogForOpenRouter() throws Exception {
        InMemorySecretStore emptyStore = new InMemorySecretStore();
        StubAiProvider openAi = new StubAiProvider(ProviderId.OPENAI, true);
        StubAiProvider openRouter = new StubAiProvider(ProviderId.OPENROUTER, false);
        AiModelInfo claude = new AiModelInfo(
                "anthropic/claude-3.7-sonnet", "Anthropic: Claude 3.7 Sonnet", ProviderId.OPENROUTER, null);
        openRouter.nextResult = CompletableFuture.completedFuture(List.of(claude));

        ModelCatalogService service = new ModelCatalogService(
                Map.of(ProviderId.OPENAI, openAi, ProviderId.OPENROUTER, openRouter),
                emptyStore);

        assertThatThrownBy(() -> service.getModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class)
                .extracting(e -> ((AiProviderException) e).errorCode())
                .isEqualTo(ErrorCode.MISSING_API_KEY);
        assertThat(openAi.callCount.get()).isZero();

        List<AiModelInfo> publicModels = service.getModels(ProviderId.OPENROUTER).get(2, TimeUnit.SECONDS);
        assertThat(publicModels).containsExactly(claude);
        assertThat(openRouter.callCount.get()).isEqualTo(1);
        assertThat(openRouter.lastApiKey.get()).isNull();
    }

    @Test
    void fetchModelsWithApiKeyDoesNotMutateSavedCacheAndRejectsUnknownProvider() throws Exception {
        InMemorySecretStore store = new InMemorySecretStore();
        store.saveApiKey(ProviderId.OPENAI, "sk-saved");
        StubAiProvider openAi = new StubAiProvider(ProviderId.OPENAI, true);
        AiModelInfo savedModel = new AiModelInfo("gpt-4o", "gpt-4o", ProviderId.OPENAI, null);
        AiModelInfo previewModel = new AiModelInfo("gpt-5", "gpt-5", ProviderId.OPENAI, null);

        openAi.nextResult = CompletableFuture.completedFuture(List.of(savedModel));
        ModelCatalogService service = new ModelCatalogService(Map.of(ProviderId.OPENAI, openAi), store);
        service.getModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS);

        openAi.nextResult = CompletableFuture.completedFuture(List.of(previewModel));
        List<AiModelInfo> previewResult = service.fetchModelsWithApiKey(ProviderId.OPENAI, "sk-unsaved-test")
                .get(2, TimeUnit.SECONDS);

        assertThat(previewResult).containsExactly(previewModel);
        assertThat(openAi.lastApiKey.get()).isEqualTo("sk-unsaved-test");
        assertThat(service.getCachedModels(ProviderId.OPENAI)).contains(List.of(savedModel));

        service.invalidateAll();
        assertThat(service.getCachedModels(ProviderId.OPENAI)).isEmpty();

        assertThatThrownBy(() -> service.getModels(ProviderId.OPENROUTER))
                .isInstanceOf(IllegalArgumentException.class);

        SecretStore failingStore = new SecretStore() {
            @Override
            public void saveApiKey(ProviderId providerId, String apiKey) {
            }

            @Override
            public Optional<String> getApiKey(ProviderId providerId) {
                throw new io.github.instantask.domain.port.SecretStoreException("DPAPI read failed");
            }

            @Override
            public void deleteApiKey(ProviderId providerId) {
            }

            @Override
            public boolean hasApiKey(ProviderId providerId) {
                return true;
            }
        };
        ModelCatalogService serviceWithBrokenStore = new ModelCatalogService(
                Map.of(ProviderId.OPENAI, openAi), failingStore);
        assertThatThrownBy(() -> serviceWithBrokenStore.refreshModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(io.github.instantask.domain.port.SecretStoreException.class);
    }

    @Test
    void coalescesConcurrentInFlightRequestsProtectsCallersFromCancelAndRetriesAfterFailure() throws Exception {
        InMemorySecretStore store = new InMemorySecretStore();
        store.saveApiKey(ProviderId.OPENAI, "sk-coalesce-key");
        StubAiProvider openAi = new StubAiProvider(ProviderId.OPENAI, true);
        ModelCatalogService service = new ModelCatalogService(Map.of(ProviderId.OPENAI, openAi), store);

        CompletableFuture<List<AiModelInfo>> pendingFirst = new CompletableFuture<>();
        openAi.nextResult = pendingFirst;

        CompletableFuture<List<AiModelInfo>> caller1 = service.getModels(ProviderId.OPENAI);
        CompletableFuture<List<AiModelInfo>> caller2 = service.getModels(ProviderId.OPENAI);
        CompletableFuture<List<AiModelInfo>> caller3 = service.refreshModels(ProviderId.OPENAI);

        assertThat(openAi.callCount.get()).isEqualTo(1);

        // Cancelling one caller's handle must not cancel the shared in-flight request for other callers
        caller1.cancel(true);

        AiModelInfo model = new AiModelInfo("gpt-4o", "gpt-4o", ProviderId.OPENAI, null);
        pendingFirst.complete(List.of(model));

        assertThat(caller2.get(2, TimeUnit.SECONDS)).containsExactly(model);
        assertThat(caller3.get(2, TimeUnit.SECONDS)).containsExactly(model);
        assertThat(service.getCachedModels(ProviderId.OPENAI)).contains(List.of(model));

        // Failed in-flight request must be cleared so subsequent retry invokes provider again
        CompletableFuture<List<AiModelInfo>> failingRefresh = new CompletableFuture<>();
        openAi.nextResult = failingRefresh;

        CompletableFuture<List<AiModelInfo>> failedCallerA = service.refreshModels(ProviderId.OPENAI);
        CompletableFuture<List<AiModelInfo>> failedCallerB = service.refreshModels(ProviderId.OPENAI);
        assertThat(openAi.callCount.get()).isEqualTo(2);

        failingRefresh.completeExceptionally(new AiProviderException(ErrorCode.TIMEOUT, 0, "Timed out"));
        assertThatThrownBy(() -> failedCallerA.get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class);
        assertThatThrownBy(() -> failedCallerB.get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AiProviderException.class);

        AiModelInfo recoveredModel = new AiModelInfo("gpt-4.1", "gpt-4.1", ProviderId.OPENAI, null);
        openAi.nextResult = CompletableFuture.completedFuture(List.of(recoveredModel));
        assertThat(service.refreshModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS))
                .containsExactly(recoveredModel);
        assertThat(openAi.callCount.get()).isEqualTo(3);

        // Invalidating while a refresh is in-flight prevents stale results from poisoning cache
        CompletableFuture<List<AiModelInfo>> staleInFlight = new CompletableFuture<>();
        openAi.nextResult = staleInFlight;
        CompletableFuture<List<AiModelInfo>> oldCaller = service.refreshModels(ProviderId.OPENAI);
        assertThat(openAi.callCount.get()).isEqualTo(4);

        store.saveApiKey(ProviderId.OPENAI, "sk-new-key");
        service.invalidate(ProviderId.OPENAI);

        AiModelInfo freshModel = new AiModelInfo("gpt-5", "gpt-5", ProviderId.OPENAI, null);
        openAi.nextResult = CompletableFuture.completedFuture(List.of(freshModel));
        assertThat(service.getModels(ProviderId.OPENAI).get(2, TimeUnit.SECONDS)).containsExactly(freshModel);
        assertThat(openAi.callCount.get()).isEqualTo(5);
        assertThat(openAi.lastApiKey.get()).isEqualTo("sk-new-key");

        // Now complete the stale request; cache must still hold freshModel
        staleInFlight.complete(List.of(model));
        assertThat(oldCaller.get(2, TimeUnit.SECONDS)).containsExactly(model);
        assertThat(service.getCachedModels(ProviderId.OPENAI)).contains(List.of(freshModel));
    }

    @Test
    void integratesAcrossRealSqliteSecretStoreAndHttpProvidersBoundary() throws Exception {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-06-01T12:00:00Z"), ZoneOffset.UTC);
        ObjectMapper objectMapper = new ObjectMapper();
        DataProtector xorProtector = new DataProtector() {
            @Override
            public byte[] protect(byte[] plaintext) {
                byte[] out = new byte[plaintext.length];
                for (int i = 0; i < plaintext.length; i++) {
                    out[i] = (byte) (plaintext[i] ^ 0x5A);
                }
                return out;
            }

            @Override
            public byte[] unprotect(byte[] ciphertext) {
                return protect(ciphertext);
            }
        };

        try (SqliteDatabase db = SqliteDatabase.openInMemory(fixedClock);
             LocalAiMockServer server = new LocalAiMockServer();
             HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
             ExecutorService streamExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            ScheduledExecutorService timeoutScheduler = Executors.newSingleThreadScheduledExecutor();
            try {
                server.on("/v1/models", exchange -> LocalAiMockServer.sendJson(exchange, 200, """
                        {
                          "data": [
                            {"id": "gpt-4o", "created": 1715367049},
                            {"id": "gpt-4o-2024-08-06", "created": 1722814719},
                            {"id": "whisper-1", "created": 1730000000}
                          ]
                        }
                        """));
                server.on("/api/v1/models", exchange -> LocalAiMockServer.sendJson(exchange, 200, """
                        {
                          "data": [
                            {
                              "id": "openai/gpt-4o",
                              "name": "OpenAI: GPT-4o",
                              "architecture": {"input_modalities": ["text", "image"]}
                            },
                            {
                              "id": "text-only/model",
                              "name": "Text Only",
                              "architecture": {"input_modalities": ["text"]}
                            }
                          ]
                        }
                        """));

                DpapiSecretStore secretStore = new DpapiSecretStore(db, xorProtector, fixedClock);
                secretStore.saveApiKey(ProviderId.OPENAI, "sk-boundary-secret-12345");

                AiProvider openAi = new OpenAiCompatibleProvider(
                        new ProviderEndpointConfig(
                                ProviderId.OPENAI, server.baseUri("/v1"), Map.of(), true,
                                Duration.ofSeconds(3), Duration.ofSeconds(5), Duration.ofSeconds(5),
                                Duration.ofSeconds(5)),
                        httpClient,
                        objectMapper,
                        new OpenAiModelListParser(objectMapper, new OpenAiVisionModelFilter()),
                        streamExecutor,
                        timeoutScheduler);
                AiProvider openRouter = new OpenAiCompatibleProvider(
                        new ProviderEndpointConfig(
                                ProviderId.OPENROUTER,
                                server.baseUri("/api/v1"),
                                Map.of(
                                        "HTTP-Referer", ProviderEndpointConfig.DEFAULT_OPENROUTER_REFERER,
                                        "X-Title", ProviderEndpointConfig.DEFAULT_OPENROUTER_TITLE),
                                false,
                                Duration.ofSeconds(3),
                                Duration.ofSeconds(5),
                                Duration.ofSeconds(5),
                                Duration.ofSeconds(5)),
                        httpClient,
                        objectMapper,
                        new OpenRouterModelListParser(objectMapper),
                        streamExecutor,
                        timeoutScheduler);

                ModelCatalogService service = new ModelCatalogService(
                        Map.of(ProviderId.OPENAI, openAi, ProviderId.OPENROUTER, openRouter),
                        secretStore);

                List<AiModelInfo> openAiModels = service.getModels(ProviderId.OPENAI).get(5, TimeUnit.SECONDS);
                List<AiModelInfo> openRouterModels = service.getModels(ProviderId.OPENROUTER).get(5, TimeUnit.SECONDS);

                assertThat(openAiModels).extracting(AiModelInfo::id).containsExactly("gpt-4o");
                assertThat(openRouterModels).extracting(AiModelInfo::id).containsExactly("openai/gpt-4o");
                assertThat(server.requests()).hasSize(2);
                assertThat(server.requests().get(0).firstHeader("Authorization"))
                        .isEqualTo("Bearer sk-boundary-secret-12345");
                assertThat(server.requests().get(1).firstHeader("Authorization")).isNull();
                assertThat(server.requests().get(1).firstHeader("X-Title")).isEqualTo("InstantAsk");
            } finally {
                timeoutScheduler.shutdownNow();
            }
        }
    }

    private static final class StubAiProvider implements AiProvider {
        private final ProviderId id;
        private final boolean requiresKey;
        private final AtomicInteger callCount = new AtomicInteger();
        private final AtomicReference<String> lastApiKey = new AtomicReference<>();
        private CompletableFuture<List<AiModelInfo>> nextResult = CompletableFuture.completedFuture(List.of());

        private StubAiProvider(ProviderId id, boolean requiresKey) {
            this.id = id;
            this.requiresKey = requiresKey;
        }

        @Override
        public ProviderId id() {
            return id;
        }

        @Override
        public boolean requiresApiKeyForModelList() {
            return requiresKey;
        }

        @Override
        public CompletableFuture<List<AiModelInfo>> listVisionModels(String apiKey) {
            callCount.incrementAndGet();
            lastApiKey.set(apiKey);
            return nextResult;
        }

        @Override
        public StreamHandle streamChat(ChatRequest request, StreamListener listener) {
            throw new UnsupportedOperationException("Not needed for catalog tests");
        }
    }

    private static final class InMemorySecretStore implements SecretStore {
        private final Map<ProviderId, String> secrets = new EnumMap<>(ProviderId.class);

        @Override
        public void saveApiKey(ProviderId providerId, String apiKey) {
            secrets.put(providerId, apiKey);
        }

        @Override
        public Optional<String> getApiKey(ProviderId providerId) {
            return Optional.ofNullable(secrets.get(providerId));
        }

        @Override
        public void deleteApiKey(ProviderId providerId) {
            secrets.remove(providerId);
        }

        @Override
        public boolean hasApiKey(ProviderId providerId) {
            return secrets.containsKey(providerId);
        }
    }
}
