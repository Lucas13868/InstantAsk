package io.github.instantask.domain.port;

import io.github.instantask.domain.model.AiModelInfo;
import io.github.instantask.domain.model.ChatRequest;
import io.github.instantask.domain.model.ProviderId;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface AiProvider {

    ProviderId id();

    boolean requiresApiKeyForModelList();

    CompletableFuture<List<AiModelInfo>> listVisionModels(String apiKey);

    StreamHandle streamChat(ChatRequest request, StreamListener listener);
}
