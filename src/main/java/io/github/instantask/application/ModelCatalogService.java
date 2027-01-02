package io.github.instantask.application;

import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.AiProvider;
import io.github.instantask.domain.port.AiProviderException;
import io.github.instantask.domain.port.AiProviderException.ErrorCode;
import io.github.instantask.domain.port.SecretStore;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

public final class ModelCatalogService {

    private final Map<ProviderId, AiProvider> providers;
    private final SecretStore secretStore;
    private final ConcurrentHashMap<ProviderId, List<AiModelInfo>> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ProviderId, CompletableFuture<List<AiModelInfo>>> inFlight =
            new ConcurrentHashMap<>();

    public ModelCatalogService(Map<ProviderId, AiProvider> providers, SecretStore secretStore) {
        Objects.requireNonNull(providers, "providers must not be null");
        this.secretStore = Objects.requireNonNull(secretStore, "secretStore must not be null");
        EnumMap<ProviderId, AiProvider> copy = new EnumMap<>(ProviderId.class);
        for (Map.Entry<ProviderId, AiProvider> entry : providers.entrySet()) {
            ProviderId key = Objects.requireNonNull(entry.getKey(), "provider key must not be null");
            AiProvider provider = Objects.requireNonNull(entry.getValue(), "provider value must not be null");
            if (provider.id() != key) {
                throw new IllegalArgumentException(
                        "Provider map key " + key + " does not match provider.id() " + provider.id());
            }
            copy.put(key, provider);
        }
        this.providers = Collections.unmodifiableMap(copy);
    }

    public CompletableFuture<List<AiModelInfo>> getModels(ProviderId providerId) {
        AiProvider provider = requireProvider(providerId);
        List<AiModelInfo> cached = cache.get(provider.id());
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        return refreshModels(providerId);
    }

    public CompletableFuture<List<AiModelInfo>> refreshModels(ProviderId providerId) {
        AiProvider provider = requireProvider(providerId);
        CompletableFuture<List<AiModelInfo>> existing = inFlight.get(providerId);
        if (existing != null) {
            return existing.copy();
        }
        CompletableFuture<List<AiModelInfo>> shared = new CompletableFuture<>();
        CompletableFuture<List<AiModelInfo>> raced = inFlight.putIfAbsent(providerId, shared);
        if (raced != null) {
            return raced.copy();
        }
        startRefresh(provider, providerId).whenComplete((models, error) -> {
            boolean stillCurrent = inFlight.remove(providerId, shared);
            if (error != null) {
                shared.completeExceptionally(unwrapCompletion(error));
            } else {
                List<AiModelInfo> immutable = List.copyOf(models);
                if (stillCurrent) {
                    cache.put(providerId, immutable);
                }
                shared.complete(immutable);
            }
        });
        return shared.copy();
    }

    public CompletableFuture<List<AiModelInfo>> fetchModelsWithApiKey(ProviderId providerId, String apiKeyOverride) {
        AiProvider provider = requireProvider(providerId);
        return provider.listVisionModels(apiKeyOverride).thenApply(List::copyOf);
    }

    public Optional<List<AiModelInfo>> getCachedModels(ProviderId providerId) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        return Optional.ofNullable(cache.get(providerId));
    }

    public void invalidate(ProviderId providerId) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        cache.remove(providerId);
        inFlight.remove(providerId);
    }

    public void invalidateAll() {
        cache.clear();
        inFlight.clear();
    }

    private CompletableFuture<List<AiModelInfo>> startRefresh(AiProvider provider, ProviderId providerId) {
        String apiKey;
        try {
            apiKey = secretStore.getApiKey(providerId).orElse(null);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        if (provider.requiresApiKeyForModelList() && (apiKey == null || apiKey.isBlank())) {
            return CompletableFuture.failedFuture(new AiProviderException(
                    ErrorCode.MISSING_API_KEY,
                    0,
                    "No API key configured for provider " + providerId.id()));
        }
        try {
            return provider.listVisionModels(apiKey);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private static Throwable unwrapCompletion(Throwable throwable) {
        Throwable current = throwable;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private AiProvider requireProvider(ProviderId providerId) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        AiProvider provider = providers.get(providerId);
        if (provider == null) {
            throw new IllegalArgumentException("No AI provider registered for " + providerId);
        }
        return provider;
    }
}
