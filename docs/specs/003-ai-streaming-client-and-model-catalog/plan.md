# Plan 003 — Cliente de IA com Streaming (OpenAI + OpenRouter) e Catálogo Dinâmico de Modelos

## 1. Estratégia de Implementação (SDD + TDD)

Seguiremos estritamente **Red → Green → Refactor** com `docs/skills/test-review/SKILL.md` integrado nos checkpoints **Red** (revisão rápida antes de implementar) e **Pós-Green/Refactor** (auditoria completa frente ao código real e fronteiras com tasks anteriores).

A implementação avança de dentro para fora:
1. Dependência `jackson-databind` no Gradle + modelos/portas de domínio.
2. Regras puras (`OpenAiVisionModelFilter`, `SensitiveDataSanitizer`, `HttpErrorClassifier`, `SseStreamParser`, `OpenAiModelListParser`, `OpenRouterModelListParser`).
3. Cliente HTTP real `OpenAiCompatibleProvider` validado via integração HTTP local (`com.sun.net.httpserver.HttpServer`).
4. Serviço de aplicação `ModelCatalogService` (testado tanto isoladamente quanto na fronteira real com `DpapiSecretStore`/SQLite + HTTP mock) + chaves i18n + wiring no `AppContext`.
5. Auditoria final `test-review` e regressão completa via `.\gradlew.bat check`.

---

## 2. Mapeamento de Requisitos → Tipo de Teste

| Requisito / Comportamento | Tipo de Teste | Classe de Teste |
|---|---|---|
| Contratos e invariantes de domínio (`AiModelInfo`, `ChatRole`, `ImageAttachment`, `ChatMessage`, `ChatRequest`, `StreamEvent`, `AiProviderException`, sanitização em `toString()`) | Unitário puro | `io.github.instantask.domain.model.AiDomainModelsTest` |
| `OpenAiVisionModelFilter` (aliases com visão, exclusão de snapshots datados `-YYYY-MM-DD`, exclusão de áudio/TTS/Whisper/DALL-E/embeddings/moderation/realtime/gpt-3.5/o1-mini/o3-mini/ft:, ordenação `created` desc, deduplicação) | Unitário puro | `io.github.instantask.domain.service.OpenAiVisionModelFilterTest` |
| `SensitiveDataSanitizer`, `HttpErrorClassifier`, `ProviderEndpointConfig` (HTTPS obrigatório para hosts remotos, loopback liberado) e parsers JSON de modelos OpenAI/OpenRouter (incluindo fallback `modality` e rejeição de `text->image`) | Unitário puro | `io.github.instantask.infrastructure.ai.AiParsersAndSecurityTest` |
| `SseStreamParser` (chunks fragmentados, UTF-8 multibyte cortado entre chunks, `\r\n`, comentários `: OPENROUTER PROCESSING`, múltiplos `data:`, deltas vazios ignorados, erro mid-stream, EOF com/sem `finish_reason`, JSON inválido, cancelamento) | Unitário puro | `io.github.instantask.infrastructure.ai.SseStreamParserTest` |
| `OpenAiCompatibleProvider` — Streaming multimodal Base64 + turnos de follow-up, omissão de `system` vazio, ausência de `temperature`/`max_tokens`/`top_p`, headers OpenRouter (`HTTP-Referer`, `X-Title`), chunks fragmentados reais sobre TCP, cancelamento idempotente, erros `401/402/404/429/500/UNSUPPORTED_VISION`, erro mid-stream, queda abrupta de conexão, timeouts (headers e idle stream), redação de API Key em erro, e `listVisionModels` OpenAI + OpenRouter (com e sem chave) | Integração HTTP local (`com.sun.net.httpserver.HttpServer`) | `io.github.instantask.infrastructure.ai.OpenAiCompatibleProviderIntegrationTest` |
| `ModelCatalogService` (cache em memória, `refreshModels`, preservação do cache em falha, OpenRouter sem API Key e com API Key, OpenAI falhando com `MISSING_API_KEY`, `fetchModelsWithApiKey`, invalidação e integração real na fronteira com `SecretStore` + `OpenAiCompatibleProvider`) | Unitário + Integração HTTP local | `io.github.instantask.application.ModelCatalogServiceTest` |
| Paridade i18n das chaves `ai.error.*` (PT-BR e EN) + wiring completo em `AppContext` e fechamento idempotente | Unitário + Integração em `@TempDir` | `I18nServiceTest` + `AppContextTest` |

---

## 3. Passos Ordenados

### Passo 1 — Dependência Jackson + Contratos de Domínio (TDD)
1. Adicionar `com.fasterxml.jackson.core:jackson-databind` ao `build.gradle.kts`.
2. **RED:** Criar `AiDomainModelsTest` cobrindo todas as invariantes de `AiModelInfo`, `ChatRole`, `ImageAttachment`, `ChatMessage`, `ChatRequest`, `StreamEvent`, `AiProviderException` (incluindo redação de `apiKey` e ausência de Base64 em `toString()`). Confirmar falha + Checkpoint Red (`test-review`).
3. **GREEN:** Implementar os registros, enums, sealed interface e portas em `domain/model` e `domain/port`.
4. **REFACTOR:** Revisar clareza e invariantes; confirmar testes verdes.

### Passo 2 — `OpenAiVisionModelFilter`, `SseStreamParser`, Parsers de Catálogo e Segurança HTTP (TDD)
1. **RED:** Criar `OpenAiVisionModelFilterTest`, `AiParsersAndSecurityTest` e `SseStreamParserTest` cobrindo todos os casos da spec. Confirmar falha + Checkpoint Red (`test-review`).
2. **GREEN:** Implementar `OpenAiVisionModelFilter`, `ProviderEndpointConfig`, `SensitiveDataSanitizer`, `HttpErrorClassifier`, `ModelListParser`, `OpenAiModelListParser`, `OpenRouterModelListParser` e `SseStreamParser`.
3. **REFACTOR:** Extrair helpers coesos e confirmar testes verdes.

### Passo 3 — `OpenAiCompatibleProvider` com Servidor HTTP Mock Local (TDD)
1. **RED:** Criar helper de servidor HTTP local (`LocalAiMockServer` baseado em `com.sun.net.httpserver.HttpServer`) e `OpenAiCompatibleProviderIntegrationTest` cobrindo streaming multimodal, follow-up, chunks fragmentados UTF-8, comentários keep-alive, cancelamento, erros HTTP/mid-stream/rede/timeouts e listagem dinâmica OpenAI e OpenRouter. Confirmar falha + Checkpoint Red (`test-review`).
2. **GREEN:** Implementar `OpenAiCompatibleProvider`.
3. **REFACTOR:** Garantir fechamento determinístico de streams/watchdog, zero vazamento de threads ou segredos e testes rápidos sem `Thread.sleep` frágil.

### Passo 4 — `ModelCatalogService`, i18n e Wiring em `AppContext` (TDD)
1. Adicionar todas as chaves `ai.error.*` em `messages_pt_BR.properties` e `messages_en.properties`.
2. **RED:** Criar `ModelCatalogServiceTest` (incluindo teste de fronteira com `OpenAiCompatibleProvider` + mock server + `SecretStore`) e expandir `I18nServiceTest` e `AppContextTest`. Confirmar falha + Checkpoint Red (`test-review`).
3. **GREEN:** Implementar `ModelCatalogService` e atualizar `AppContext` (wiring de `HttpClient`, `ObjectMapper`, provedores OpenAI/OpenRouter, `ModelCatalogService` e shutdown limpo em `close()`).
4. **REFACTOR:** Revisar acoplamentos e ciclo de vida.

### Passo 5 — Auditoria `test-review` (Pós-Green), Regressão Completa e Roadmap
1. Executar Checkpoint 2 (`test-review` completo) auditando todos os testes criados/alterados e fronteiras frente ao código real e às dependências instaladas; aplicar ajustes se houver achados.
2. Executar `.\gradlew.bat check` garantindo 100% da suíte verde (Tasks 001, 002 e 003).
3. Marcar Task 003 como concluída (`[x]`) em `docs/roadmap.md`.

---

## 4. Arquivos Previstos

### Produção (`src/main/`)
- `build.gradle.kts` (atualizado com `jackson-databind`)
- `src/main/java/io/github/instantask/domain/model/AiModelInfo.java`
- `src/main/java/io/github/instantask/domain/model/ChatRole.java`
- `src/main/java/io/github/instantask/domain/model/ImageAttachment.java`
- `src/main/java/io/github/instantask/domain/model/ChatMessage.java`
- `src/main/java/io/github/instantask/domain/model/ChatRequest.java`
- `src/main/java/io/github/instantask/domain/model/StreamEvent.java`
- `src/main/java/io/github/instantask/domain/port/AiProvider.java`
- `src/main/java/io/github/instantask/domain/port/AiProviderException.java`
- `src/main/java/io/github/instantask/domain/port/StreamHandle.java`
- `src/main/java/io/github/instantask/domain/port/StreamListener.java`
- `src/main/java/io/github/instantask/domain/service/OpenAiVisionModelFilter.java`
- `src/main/java/io/github/instantask/infrastructure/ai/ProviderEndpointConfig.java`
- `src/main/java/io/github/instantask/infrastructure/ai/SensitiveDataSanitizer.java`
- `src/main/java/io/github/instantask/infrastructure/ai/HttpErrorClassifier.java`
- `src/main/java/io/github/instantask/infrastructure/ai/ModelListParser.java`
- `src/main/java/io/github/instantask/infrastructure/ai/OpenAiModelListParser.java`
- `src/main/java/io/github/instantask/infrastructure/ai/OpenRouterModelListParser.java`
- `src/main/java/io/github/instantask/infrastructure/ai/SseStreamParser.java`
- `src/main/java/io/github/instantask/infrastructure/ai/OpenAiCompatibleProvider.java`
- `src/main/java/io/github/instantask/application/ModelCatalogService.java`
- `src/main/java/io/github/instantask/app/AppContext.java` (atualizado)
- `src/main/resources/i18n/messages_pt_BR.properties` (atualizado)
- `src/main/resources/i18n/messages_en.properties` (atualizado)

### Testes (`src/test/`)
- `src/test/java/io/github/instantask/domain/model/AiDomainModelsTest.java`
- `src/test/java/io/github/instantask/domain/service/OpenAiVisionModelFilterTest.java`
- `src/test/java/io/github/instantask/infrastructure/ai/AiParsersAndSecurityTest.java`
- `src/test/java/io/github/instantask/infrastructure/ai/SseStreamParserTest.java`
- `src/test/java/io/github/instantask/infrastructure/ai/LocalAiMockServer.java`
- `src/test/java/io/github/instantask/infrastructure/ai/OpenAiCompatibleProviderIntegrationTest.java`
- `src/test/java/io/github/instantask/application/ModelCatalogServiceTest.java`
- `src/test/java/io/github/instantask/infrastructure/i18n/I18nServiceTest.java` (atualizado)
- `src/test/java/io/github/instantask/app/AppContextTest.java` (atualizado)
