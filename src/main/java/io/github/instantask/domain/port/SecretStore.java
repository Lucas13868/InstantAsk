package io.github.instantask.domain.port;

import io.github.instantask.domain.model.ProviderId;
import java.util.Optional;

public interface SecretStore {

    void saveApiKey(ProviderId providerId, String apiKey);

    Optional<String> getApiKey(ProviderId providerId);

    void deleteApiKey(ProviderId providerId);

    boolean hasApiKey(ProviderId providerId);
}
