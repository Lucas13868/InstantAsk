# Spec 003 — Cliente de IA com Streaming (OpenAI + OpenRouter) e Catálogo Dinâmico de Modelos

## 1. Objetivo

Construir a camada de integração com provedores de IA multimodais do **InstantAsk** (OpenAI e OpenRouter), pronta para ser consumida pelas sessões de conversa (Task 006), orquestração de captura (Task 007) e seletor unificado de modelos na UI (Task 010):
- Contratos limpos de domínio (`AiProvider`, `AiModelInfo`, `ChatRequest`, `ChatMessage`, `ChatRole`, `ImageAttachment`, `StreamEvent`, `StreamListener`, `StreamHandle`, `AiProviderException`).
- Cliente HTTP assíncrono `OpenAiCompatibleProvider` baseado em `java.net.http.HttpClient` + `Jackson` com suporte a:
  - Requisições multimodais (texto + imagem em `data:<mediaType>;base64,...`) e turnos de follow-up em texto plano.
  - Streaming Server-Sent Events (SSE) cancelável, resiliente a chunks fragmentados (inclusive caracteres UTF-8 multibyte), comentários keep-alive (ex.: `: OPENROUTER PROCESSING`), erros embutidos no stream e *idle timeout*.
  - Classificação precisa e sanitizada de erros HTTP/rede/timeout/visão sem jamais vazar API Keys ou payloads Base64 em logs ou exceções.
- Busca dinâmica de catálogo de modelos com visão em **ambos** os provedores:
  - **OpenAI (`GET /v1/models`):** filtro determinístico `OpenAiVisionModelFilter` mantendo apenas aliases principais de famílias chat com visão (ocultando snapshots datados `-YYYY-MM-DD` e modelos não-visão/áudio/imagem-only/embeddings), ordenado por `created` decrescente.
  - **OpenRouter (`GET /api/v1/models`):** filtrando modelos que aceitam entrada de imagem (`architecture.input_modalities` contendo `"image"`, com fallback para lado de entrada de `architecture.modality`), suportando listagem mesmo sem API Key cadastrada (enviando `Authorization` apenas quando a chave existe).
- Serviço de aplicação `ModelCatalogService` com cache em memória por provedor, atualização explícita (`refresh`) e validação de chave antes de salvar.
- Integração limpa no `AppContext` com ciclo de vida fechado (`close()`) e mensagens de erro i18n em PT-BR e EN.

---

## 2. Escopo

### O que ENTRA nesta task
- Dependência Gradle de produção: `com.fasterxml.jackson.core:jackson-databind`.
- Modelos de domínio em `io.github.instantask.domain.model`: `AiModelInfo`, `ChatRole`, `ImageAttachment`, `ChatMessage`, `ChatRequest`, `StreamEvent` (`sealed interface`: `Delta | Completed | Cancelled | Failed`).
- Portas e exceções em `io.github.instantask.domain.port`: `AiProvider`, `StreamListener`, `StreamHandle`, `AiProviderException` (com `ErrorCode`).
- Serviço puro de domínio em `io.github.instantask.domain.service`: `OpenAiVisionModelFilter`.
- Infraestrutura IA em `io.github.instantask.infrastructure.ai`:
  - `ProviderEndpointConfig` (validação HTTPS para hosts remotos + permissão a loopback para testes/futuros modelos locais; headers OpenRouter `HTTP-Referer: https://github.com/Lucas13868/InstantAsk` e `X-Title: InstantAsk`).
  - `SensitiveDataSanitizer` (redação de API Keys e tokens Bearer/sk-* em logs e mensagens de erro).
  - `HttpErrorClassifier` (mapeamento determinístico de status HTTP e corpo de erro para `AiProviderException.ErrorCode`).
  - `SseStreamParser` (parser incremental UTF-8 compatível com SSE e OpenAI/OpenRouter).
  - `ModelListParser`, `OpenAiModelListParser`, `OpenRouterModelListParser`.
  - `OpenAiCompatibleProvider` (implementação unificada de `AiProvider` para OpenAI e OpenRouter).
- Serviço de aplicação em `io.github.instantask.application`: `ModelCatalogService`.
- Chaves i18n `ai.error.*` em `messages_pt_BR.properties` e `messages_en.properties`.
- Wiring de provedores, `HttpClient`, executors e `ModelCatalogService` no `AppContext`.

### O que NÃO ENTRA nesta task
- `BubbleConversationSession` e máquina de estados de conversa do balão (Task 006).
- Redimensionamento/compressão de imagem da tela capturada (Task 004 / Task 009 — esta task recebe `ImageAttachment` já preparado).
- Componente UI de seletor pesquisável de modelos (Task 010).
- Provedores locais (Ollama / LM Studio) ou Anthropic/Gemini nativos (fora do escopo v1).

---

## 3. Contratos e Modelos

### 3.1 Modelos de Domínio (`io.github.instantask.domain.model`)

- **`ChatRole`** (`enum`):
  - `USER("user")`, `ASSISTANT("assistant")`.
  - `String apiValue()`.

- **`ImageAttachment`** (`record`):
  - `byte[] data`: obrigatório, não nulo e não vazio (`data.length > 0`). Cópia defensiva no construtor e no accessor `data()`.
  - `String mediaType`: obrigatório, normalizado (`trim().toLowerCase(Locale.ROOT)`), restrito a `"image/jpeg"`, `"image/png"` ou `"image/webp"`.
  - `String toDataUri()`: retorna `"data:" + mediaType + ";base64," + Base64.getEncoder().encodeToString(data)`.
  - `equals`/`hashCode` por conteúdo (`Arrays.equals`/`Arrays.hashCode`).
  - `toString()` **nunca** inclui bytes nem Base64 (formato: `ImageAttachment[mediaType=..., sizeBytes=...]`).

- **`ChatMessage`** (`record`):
  - `ChatRole role`: obrigatório.
  - `String text`: obrigatório (após `trim()`, não vazio).
  - `ImageAttachment image`: anulável; **proibido** quando `role != ChatRole.USER` (`IllegalArgumentException`).
  - Helper `Optional<ImageAttachment> imageOptional()`.
  - Fábricas estáticas: `user(String text)`, `userWithImage(String text, ImageAttachment image)`, `assistant(String text)`.

- **`ChatRequest`** (`record`):
  - `String apiKey`: obrigatório (após `trim()`, não vazio).
  - `String modelId`: obrigatório (após `trim()`, não vazio).
  - `String systemPrompt`: opcional (`null` → `""`, normalizado com `trim()`).
  - `List<ChatMessage> messages`: obrigatório, não vazio, sem elementos nulos, imutável (`List.copyOf`). A primeira e a última mensagem devem ter `role == ChatRole.USER`.
  - `toString()` **sempre** mascara `apiKey` como `"[REDACTED]"`.

- **`AiModelInfo`** (`record`):
  - `String id`: obrigatório (trimmed, não vazio).
  - `String displayName`: opcional (`null` ou em branco assume `id`; trimmed).
  - `ProviderId providerId`: obrigatório.
  - `Instant createdAt`: anulável. Helper `Optional<Instant> createdAtOptional()`.

- **`StreamEvent`** (`sealed interface`):
  - `record Delta(String text) implements StreamEvent` — `text` não nulo e não vazio (`!text.isEmpty()`, **preservando** espaços e quebras de linha, sem `trim()`).
  - `record Completed(String finishReason) implements StreamEvent` — `finishReason` anulável; helper `Optional<String> finishReasonOptional()`.
  - `record Cancelled() implements StreamEvent` — emitido quando o stream é cancelado via `StreamHandle.cancel()` antes de concluir/falhar.
  - `record Failed(AiProviderException error) implements StreamEvent` — `error` não nulo.

### 3.2 Portas e Exceções (`io.github.instantask.domain.port`)

- **`AiProviderException`** (`RuntimeException`):
  - `enum ErrorCode`:
    - `MISSING_API_KEY`
    - `UNAUTHORIZED`
    - `PAYMENT_REQUIRED`
    - `RATE_LIMITED`
    - `MODEL_NOT_FOUND`
    - `UNSUPPORTED_VISION`
    - `BAD_REQUEST`
    - `SERVER_ERROR`
    - `TIMEOUT`
    - `NETWORK_ERROR`
    - `INVALID_RESPONSE`
  - Métodos: `ErrorCode errorCode()`, `int httpStatus()` (`0` quando não aplicável), `Optional<String> providerMessage()`, `String i18nKey()` (`"ai.error." + errorCode.name().toLowerCase(Locale.ROOT)`).

- **`StreamListener`** (`@FunctionalInterface`):
  - `void onEvent(StreamEvent event);`

- **`StreamHandle`** (`interface extends AutoCloseable`):
  - `void cancel();` — idempotente e não bloqueante.
  - `boolean isDone();`
  - `boolean isCancelled();`
  - `CompletableFuture<Void> completionFuture();` — conclui normalmente assim que o evento terminal único (`Completed`, `Cancelled` ou `Failed`) tiver sido entregue ao `StreamListener`.
  - `@Override default void close() { cancel(); }`

- **`AiProvider`** (`interface`):
  - `ProviderId id();`
  - `boolean requiresApiKeyForModelList();`
  - `CompletableFuture<List<AiModelInfo>> listVisionModels(String apiKey);`
  - `StreamHandle streamChat(ChatRequest request, StreamListener listener);`

### 3.3 `OpenAiVisionModelFilter` (`io.github.instantask.domain.service`)

Regra pura e determinística para filtrar modelos retornados por `GET /v1/models` da OpenAI:
- `boolean isSupportedVisionChatModel(String modelId)`:
  1. Rejeita `null`, branco ou prefixo `ft:` (fine-tuned).
  2. Rejeita snapshots datados no padrão `-YYYY-MM-DD` no final do ID (`.*-\d{4}-\d{2}-\d{2}$`) e sufixos numéricos legados de snapshot (`.*-\d{4}(-preview)?$`, ex.: `gpt-4-0613`, `gpt-4-1106-preview`).
  3. Rejeita qualquer modelo contendo tokens não-visão/especializados: `whisper`, `tts`, `dall-e`, `gpt-image`, `-image`, `image-`, `embedding`, `moderation`, `realtime`, `audio`, `transcribe`, `search`, `deep-research`, `codex`, `instruct`, `sora`, `computer-use`, `babbage`, `davinci`, `curie`, `ada`, `gpt-3.5`, `o1-mini`, `o1-preview`, `o3-mini`.
  4. Aceita famílias conhecidas de chat multimodal:
     - `gpt-4o`, `gpt-4o-*`, `chatgpt-4o`, `chatgpt-4o-*`
     - `gpt-4-turbo`, `gpt-4-turbo-*`, `gpt-4-vision`, `gpt-4-vision-*`
     - `gpt-4.1`, `gpt-4.1-*`, `gpt-4.5`, `gpt-4.5-*`
     - `gpt-5` e futuras gerações `gpt-N` (`^gpt-([5-9]|\d{2,})(\.\d+)?(-.*)?$`)
     - `o1`, `o1-*`, `o3`, `o3-*`, `o4`, `o4-*` (exceto os já bloqueados na etapa 3, como `o1-mini`, `o1-preview`, `o3-mini`).
- `List<AiModelInfo> filterAndSort(List<AiModelInfo> candidates)`:
  - Mantém apenas modelos aceitos por `isSupportedVisionChatModel`.
  - Deduplica por `id` case-insensitive (preservando o registro com `createdAt` mais recente).
  - Ordena por `createdAt` decrescente (`null` por último), com desempate por `id` ascendente case-insensitive.

### 3.4 `OpenRouterModelListParser` (`io.github.instantask.infrastructure.ai`)

Regra determinística para `GET /api/v1/models` do OpenRouter:
- Lê o array `data` do JSON.
- Mantém apenas modelos que suportam entrada de imagem:
  1. Se `architecture.input_modalities` existir como array não vazio: aceita se contiver `"image"` (case-insensitive).
  2. Caso contrário (fallback), se `architecture.modality` existir como string: inspeciona o lado de entrada (substring anterior a `"->"` quando presente, ou a string inteira caso ausente) e aceita se contiver `"image"` (case-insensitive) — garantindo que modelos `"text->image"` (geração de imagem sem entrada de imagem) sejam rejeitados.
- Extrai `id`, `name` (fallback para `id`), `ProviderId.OPENROUTER` e `created` (quando presente e `> 0`).
- Deduplica por `id` case-insensitive e ordena por `displayName` ascendente (case-insensitive), desempate por `id` ascendente.

### 3.5 `ProviderEndpointConfig` & `OpenAiCompatibleProvider`

- **Segurança de URL (`ProviderEndpointConfig`):**
  - Exige esquema `https` para qualquer host externo.
  - Permite `http` apenas para hosts de loopback (`localhost`, `127.0.0.1`, `::1`, `[::1]`) para suportar testes com servidor local e futuros servidores locais.
- **Configurações padrão:**
  - OpenAI: `baseUri = https://api.openai.com/v1`, `requiresApiKeyForModelList = true`, headers extras vazios.
  - OpenRouter: `baseUri = https://openrouter.ai/api/v1`, `requiresApiKeyForModelList = false`, headers extras `HTTP-Referer: https://github.com/Lucas13868/InstantAsk` e `X-Title: InstantAsk`.
  - Timeouts padrão: `connectTimeout = 15s`, `catalogTimeout = 20s`, `chatResponseHeaderTimeout = 30s`, `streamIdleTimeout = 60s` (todos configuráveis por construtor para testes determinísticos rápidos).
- **Payload `POST <baseUri>/chat/completions`:**
  - Envia `model`, `stream: true` e `messages`.
  - **Não** envia `temperature`, `max_tokens` nem `top_p` (PRD RF02).
  - Omite mensagem `system` quando `systemPrompt` está vazio.
  - Mensagem de usuário com imagem envia `content` como array: `[{"type":"text","text":"..."},{"type":"image_url","image_url":{"url":"data:<mediaType>;base64,..."}}]`.
  - Mensagens sem imagem (follow-ups e respostas anteriores do assistente) enviam `content` como string simples.
- **Contrato de Streaming (`streamChat`):**
  - Executa de forma assíncrona (Virtual Threads), nunca bloqueando quem chama.
  - Garante **exatamente um** evento terminal (`Completed`, `Cancelled` ou `Failed`) para o `StreamListener`.
  - Após `cancel()`, nenhum evento `Delta`, `Completed` ou `Failed` é entregue ao listener; a conexão/stream subjacente é fechada imediatamente.
  - Comentários SSE (`:...`, ex.: `: OPENROUTER PROCESSING`) são ignorados sem erro e reiniciam o watchdog de `streamIdleTimeout`.
  - `choices[0].delta.content` nulo ou vazio (`""`) é ignorado (não gera `Delta` vazio).
  - Erro JSON embutido em evento SSE (`{"error": {...}}`) encerra o stream com `Failed`.
  - EOF antes de `[DONE]`: se `finish_reason` já foi recebido, conclui com `Completed`; caso contrário, encerra com `Failed(NETWORK_ERROR)`.
- **Sanitização (`SensitiveDataSanitizer`):**
  - API Key e padrões `Bearer ...` / `sk-...` nunca aparecem em logs nem em mensagens de `AiProviderException`.

### 3.6 `ModelCatalogService` (`io.github.instantask.application`)

Dependências via construtor: `Map<ProviderId, AiProvider> providers`, `SecretStore secretStore`.
- `CompletableFuture<List<AiModelInfo>> getModels(ProviderId providerId)`: retorna cache em memória se disponível; caso contrário chama `refreshModels(providerId)`.
- `CompletableFuture<List<AiModelInfo>> refreshModels(ProviderId providerId)`:
  - Obtém chave via `secretStore.getApiKey(providerId).orElse(null)`.
  - Se o provedor exigir API Key para listagem e ela estiver ausente, retorna `CompletableFuture.failedFuture(new AiProviderException(MISSING_API_KEY, ...))`.
  - Se o provedor não exigir (OpenRouter), consulta mesmo sem chave (e envia `Authorization` se a chave existir).
  - Atualiza o cache em memória apenas em caso de sucesso; falhas preservam o cache anterior.
- `CompletableFuture<List<AiModelInfo>> fetchModelsWithApiKey(ProviderId providerId, String apiKeyOverride)`:
  - Consulta diretamente o provedor usando a chave informada (útil para validar uma chave digitada antes de salvar) sem sobrescrever o cache da chave salva.
- `Optional<List<AiModelInfo>> getCachedModels(ProviderId providerId)`
- `void invalidate(ProviderId providerId)` / `void invalidateAll()`

---

## 4. Casos de Borda e Tratamento de Erros

1. **Chunks SSE fragmentados:** evento `data: {"choices":...}` dividido em múltiplos pacotes TCP (inclusive quebrando um caractere UTF-8 multibyte como `ç`, `ã`, `🚀` no meio) deve reconstruir o texto exato sem corrupção.
2. **Múltiplos eventos no mesmo chunk & comentários keep-alive:** `: OPENROUTER PROCESSING\n\n` intercalado com múltiplos `data:` no mesmo pacote funciona corretamente e reseta o watchdog de timeout.
3. **Cancelamento em andamento:** chamar `StreamHandle.cancel()` durante um stream ativo (ou bloqueado aguardando próximo chunk) fecha a stream imediatamente, dispara `Cancelled` uma única vez, completa `completionFuture()` e impede qualquer `Delta`/`Failed` posterior. Chamar `cancel()` duas vezes é idempotente.
4. **Erros HTTP:**
   - `401` / `403` → `UNAUTHORIZED`
   - `402` → `PAYMENT_REQUIRED`
   - `429` → `RATE_LIMITED`
   - `400` / `422` indicando modelo sem suporte a imagem/visão → `UNSUPPORTED_VISION`
   - `404` de modelo inexistente → `MODEL_NOT_FOUND`
   - Outros `400` / `422` → `BAD_REQUEST`
   - `500` / `502` / `503` → `SERVER_ERROR`
5. **Timeouts:**
   - Servidor atrasa resposta de headers além de `requestTimeout` → `TIMEOUT` (tanto em `listVisionModels` quanto em `streamChat`).
   - Servidor envia headers `200` + 1 chunk e trava além de `streamIdleTimeout` → `TIMEOUT` (sem travar indefinidamente).
6. **Queda abrupta / JSON malformado / erro mid-stream:**
   - Conexão derrubada antes de `[DONE]` e sem `finish_reason` → `NETWORK_ERROR`.
   - JSON truncado/corrompido em evento SSE ou em `/models` → `INVALID_RESPONSE`.
   - Evento SSE com `{"error":{"message":"...","code":429}}` durante HTTP 200 → `Failed` classificado adequadamente.
7. **Segurança e sanitização:**
   - `ProviderEndpointConfig` rejeita `http://api.openai.com/v1` (HTTP não-loopback).
   - Se o servidor devolver a API Key no corpo do erro HTTP, `AiProviderException` a substitui por `[REDACTED]`.
   - `ChatRequest.toString()` nunca revela `apiKey`; `ImageAttachment.toString()` nunca revela bytes/Base64.
8. **Filtros de catálogo:**
   - OpenAI descarta `gpt-4o-2024-08-06`, `gpt-4.1-2025-04-14`, `whisper-1`, `tts-1`, `dall-e-3`, `gpt-image-1`, `text-embedding-3-large`, `omni-moderation-latest`, `gpt-4o-realtime-preview`, `gpt-4o-audio-preview`, `gpt-4o-transcribe`, `gpt-4o-search-preview`, `gpt-3.5-turbo`, `o1-mini`, `o1-preview`, `o3-mini`, `ft:gpt-4o:...`, e mantém aliases principais (`gpt-4o`, `gpt-4o-mini`, `gpt-4.1`, `gpt-5`, `o1`, `o3`, `o4-mini`, `gpt-4-turbo`, etc.) ordenados por `created` desc.
   - OpenRouter mantém apenas modelos com `"image"` em `architecture.input_modalities` ou no lado de entrada de `architecture.modality` (descartando `"text->text"` e `"text->image"`).
9. **Cache do `ModelCatalogService`:**
   - Chamadas repetidas a `getModels` usam o cache sem nova requisição HTTP.
   - `refreshModels` força nova requisição; se falhar, mantém o cache válido anterior intacto.
   - OpenRouter lista catálogo mesmo com `SecretStore` vazio; OpenAI falha com `MISSING_API_KEY` sem disparar requisição HTTP.

---

## 5. Critérios de Aceite

- [x] Contratos de domínio (`AiModelInfo`, `ChatRole`, `ImageAttachment`, `ChatMessage`, `ChatRequest`, `StreamEvent`, `AiProvider`, `StreamHandle`, `AiProviderException`) implementados e validados por testes unitários.
- [x] `OpenAiVisionModelFilter` validado por testes unitários exaustivos (aliases com visão, snapshots datados excluídos, modelos não-visão/áudio/embeddings/imagem-only excluídos, ordenação por `created` desc e deduplicação).
- [x] `SseStreamParser`, `HttpErrorClassifier`, `SensitiveDataSanitizer`, `OpenAiModelListParser` e `OpenRouterModelListParser` validados por testes unitários focados em bordas.
- [x] `OpenAiCompatibleProvider` validado em testes de integração HTTP local (`com.sun.net.httpserver.HttpServer`) para OpenAI e OpenRouter cobrindo: payload multimodal Base64 + follow-ups, headers OpenRouter (`HTTP-Referer` + `X-Title`), chunks SSE fragmentados (incluindo UTF-8 multibyte), comentários keep-alive, cancelamento idempotente, erros `401/402/404/429/500/UNSUPPORTED_VISION`, erro mid-stream, queda abrupta de conexão, timeouts (headers e idle stream) e listagem dinâmica de modelos em ambos os provedores.
- [x] `ModelCatalogService` validado com testes cobrindo cache, `refreshModels`, preservação do cache em falha, OpenRouter sem API Key, OpenAI sem API Key (`MISSING_API_KEY`) e `fetchModelsWithApiKey`.
- [x] Chaves `ai.error.*` adicionadas com 100% de paridade em `messages_pt_BR.properties` e `messages_en.properties`.
- [x] `AppContext` atualizado com wiring dos provedores e `ModelCatalogService`, com encerramento limpo no `close()`.
- [x] Auditoria `test-review` aplicada nos checkpoints Red e Pós-Green, e `.\gradlew.bat check` passa 100% verde sem regressões.
