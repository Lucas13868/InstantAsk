# Spec 002 — Persistência Local (SQLite), Perfis, Configurações e DPAPI

## 1. Objetivo

Construir a camada completa de persistência local e segurança de credenciais do **InstantAsk**:
- Geração determinística/monotônica de identificadores **UUID v7 (RFC 9562)** e conversão binária big-endian para `BLOB` de 16 bytes (`UuidBytes`).
- Infraestrutura **SQLite** com `PRAGMA foreign_keys = ON`, `PRAGMA journal_mode = WAL`, `PRAGMA busy_timeout = 5000` e sistema versionado de migrations idempotentes (schema v1 completo incluindo `settings`, `secrets`, `profiles`, `conversations`, `messages` e índices).
- Modelos de domínio imutáveis (`ProviderId`, `WheelMode`, `ProfileIcon`, `Profile`, `ProfileDraft`, `AppSettings`) e portas de repositório (`ProfileRepository`, `SettingsRepository`, `SecretStore`).
- Implementações SQLite (`SqliteProfileRepository`, `SqliteSettingsRepository`) e armazenamento seguro de API Keys por provedor via **Windows DPAPI** (`DpapiSecretStore` + `WindowsDpapiDataProtector`) na tabela dedicada `secrets`.
- Caso de uso `ProfileService` em `application/` encapsulando CRUD, reordenação, seed idempotente dos 3 perfis iniciais na primeira execução e regra de re-seleção automática do perfil ativo ao excluir (RF01).
- Integração limpa no `AppContext` com suporte a diretório de dados configurável (para isolamento total de testes).

---

## 2. Escopo

### O que ENTRA nesta task
- Dependências Gradle: `org.xerial:sqlite-jdbc`, `net.java.dev.jna:jna`, `net.java.dev.jna:jna-platform`.
- `UuidV7Generator` e `UuidBytes` em `io.github.instantask.domain.service`.
- Modelos de domínio em `io.github.instantask.domain.model`: `ProviderId`, `WheelMode`, `ProfileIcon`, `Profile`, `ProfileDraft`, `AppSettings`.
- Portas e exceções em `io.github.instantask.domain.port`: `ProfileRepository`, `SettingsRepository`, `SecretStore`, `PersistenceException`, `SecretStoreException`.
- Caso de uso `ProfileService` em `io.github.instantask.application` (CRUD, reordenação, seleção de perfil ativo, seed idempotente de primeira execução, regra RF01 ao excluir perfil ativo).
- Infraestrutura SQLite em `io.github.instantask.infrastructure.persistence`: `AppPaths`, `SqliteDatabase`, `DatabaseMigrator`, `SqliteSettingsRepository`, `SqliteProfileRepository`.
- Infraestrutura DPAPI em `io.github.instantask.infrastructure.win32`: `DataProtector`, `WindowsDpapiDataProtector`, `DpapiSecretStore`.
- Chaves i18n dos 3 perfis iniciais (*Professor de Inglês*, *Explicar Código*, *Tradutor*) em `messages_pt_BR.properties` e `messages_en.properties`.
- Integração no `AppContext` (e persistência de troca de idioma na janela mínima `InstantAskApp`).

### O que NÃO ENTRA nesta task
- `HistoryRepository` e `JpegImageStorage` (Task 009 — embora as tabelas `conversations` e `messages` já sejam criadas na Migration V1 para validar `BLOB(16)` e `ON DELETE SET NULL`).
- Cliente HTTP OpenAI/OpenRouter (Task 003).
- Hotkeys globais, single-instance lock ou `Win32StartupManager` no Registro do Windows (Task 005 — nesta task `startWithWindows` é apenas persistido em `AppSettings`).
- Telas de CRUD de perfis ou configurações na UI (Task 010).

---

## 3. Contratos e Modelos

### 3.1 `UuidV7Generator` & `UuidBytes` (`io.github.instantask.domain.service`)
- **`UuidV7Generator`:**
  - Construtores: `UuidV7Generator(Clock clock)` (usa `SecureRandom`) e `UuidV7Generator(Clock clock, RandomGenerator random)`.
  - `UUID next()`: gera UUID v7 conforme **RFC 9562 Seção 5.7 e Seção 6.2 (Method 1 — contador monotônico de 12 bits em `rand_a`)**:
    - Bits 0..47: timestamp Unix em milissegundos (big-endian).
    - Bits 48..51: versão `7` (`0111`).
    - Bits 52..63: contador monotônico de 12 bits (`rand_a`). Ao avançar o milissegundo, inicia em faixa aleatória `[0, 2047]`; em chamadas no mesmo milissegundo (ou recuo leve de relógio), incrementa em +1; em rollover (`> 0xFFF`), avança o timestamp interno em +1 ms e zera o contador.
    - Bits 64..65: variante RFC 9562 (`10`, ou seja, `uuid.variant() == 2`).
    - Bits 66..127: 62 bits aleatórios (`rand_b`).
  - Garante `uuid.version() == 7`, `uuid.variant() == 2`, thread-safety (`synchronized`) e monotonicidade binária estrita (`Arrays.compareUnsigned(toBytes(a), toBytes(b)) < 0`) para chamadas consecutivas.
- **`UuidBytes`:**
  - `static byte[] toBytes(UUID uuid)`: converte para `byte[16]` big-endian; rejeita `null` (`NullPointerException`).
  - `static UUID fromBytes(byte[] bytes)`: converte de `byte[16]` big-endian; rejeita `null` (`NullPointerException`) e `length != 16` (`IllegalArgumentException`).

### 3.2 Modelos de Domínio (`io.github.instantask.domain.model`)
- **`ProviderId`** (enum):
  - `OPENAI("openai")`, `OPENROUTER("openrouter")`.
  - `String id()`, `static ProviderId fromId(String id)` (case-insensitive após `trim()`; lança `IllegalArgumentException` se nulo/vazio/desconhecido).
- **`WheelMode`** (enum):
  - `HOLD_AND_RELEASE("hold_and_release")`, `PRESS_AND_CLICK("press_and_click")`.
  - `String id()`, `static WheelMode fromId(String id)`.
- **`ProfileIcon`** (enum — ícones monocromáticos dev-first):
  - `BOOK("book")`, `CODE("code")`, `LANGUAGES("languages")`, `TERMINAL("terminal")`, `SEARCH("search")`, `LIGHTBULB("lightbulb")`, `MESSAGE("message")`, `WRENCH("wrench")`, `FILE_TEXT("file_text")`, `EYE("eye")`, `GLOBE("globe")`, `CHECK_CIRCLE("check_circle")`.
  - `String id()`, `static ProfileIcon fromId(String id)`.
- **`ProfileDraft`** (`record`):
  - `String name`: obrigatório (após `trim()`, não vazio, máx. 80 caracteres).
  - `ProfileIcon icon`: obrigatório (não nulo).
  - `String color`: obrigatório, normalizado (`trim().toUpperCase(Locale.ROOT)`), formato `#RRGGBB` (`^#[0-9A-F]{6}$`).
  - `String personality`: opcional (`null` → `""`, normalizado com `trim()`, máx. 4000 caracteres).
  - `String instruction`: obrigatório (após `trim()`, não vazio, máx. 4000 caracteres).
- **`Profile`** (`record`):
  - `UUID id` (não nulo)
  - `String name` (mesmas regras de `ProfileDraft`)
  - `ProfileIcon icon` (não nulo)
  - `String color` (mesmas regras de `ProfileDraft`)
  - `String personality` (`null` → `""`, trimmed, máx. 4000)
  - `String instruction` (obrigatório, trimmed, máx. 4000)
  - `int sortOrder` (`>= 0`)
  - `Instant createdAt` (não nulo)
  - `Instant updatedAt` (não nulo)
- **`AppSettings`** (`record`):
  - `ProviderId activeProvider` (não nulo; padrão `ProviderId.OPENAI`)
  - `Map<ProviderId, String> modelsByProvider` (mapa imutável; valores são trimmed; entradas nulas ou em branco não são armazenadas)
  - `UUID activeProfileId` (anulável; `null` quando nenhum perfil está selecionado)
  - `AppLocale locale` (não nulo)
  - `String captureHotkey` (trimmed, não vazio; padrão `"Ctrl+Shift+A"`)
  - `String wheelHotkey` (trimmed, não vazio; padrão `"Alt+Q"`)
  - `WheelMode wheelMode` (não nulo; padrão `WheelMode.HOLD_AND_RELEASE`)
  - `boolean pinBubbleByDefault` (padrão `true`)
  - `int historyRetentionDays` (intervalo `[1, 365]`; padrão `14`)
  - `boolean saveHistoryImages` (padrão `true`)
  - `boolean startWithWindows` (padrão `false`)
  - Métodos auxiliares:
    - `static AppSettings defaults(AppLocale initialLocale)`
    - `Optional<String> modelFor(ProviderId providerId)`
    - `Optional<String> activeModel()`
    - `Optional<UUID> activeProfileIdOptional()`
    - Withers imutáveis: `withActiveProvider(...)`, `withModel(ProviderId, String)`, `withActiveProfileId(UUID)`, `withLocale(AppLocale)`.

### 3.3 Portas (`io.github.instantask.domain.port`)
- **`ProfileRepository`:**
  - `List<Profile> findAllOrdered()` — ordenado por `sort_order ASC, id ASC`.
  - `Optional<Profile> findById(UUID id)`
  - `Profile save(Profile profile)` — insere ou atualiza (upsert por `id`).
  - `boolean deleteById(UUID id)` — retorna `true` se existia e foi removido.
  - `void updateSortOrders(List<UUID> orderedIds)` — atualiza `sort_order` (`0..n-1`) atomicamente em transação.
  - `int count()`
- **`SettingsRepository`:**
  - `AppSettings load(AppLocale fallbackLocale)` — carrega chaves persistidas aplicando padrões para chaves ausentes.
  - `void save(AppSettings settings)` — persiste todas as configurações em transação única.
  - `Optional<String> findRaw(String key)` — leitura de metadados internos (ex.: flag de seed).
  - `void putRaw(String key, String value)` — gravação de metadados internos.
- **`SecretStore`:**
  - `void saveApiKey(ProviderId providerId, String apiKey)` — valida não nulo e não em branco, faz `trim()`, criptografa via DPAPI e persiste na tabela `secrets`.
  - `Optional<String> getApiKey(ProviderId providerId)` — descriptografa via DPAPI e retorna a chave.
  - `void deleteApiKey(ProviderId providerId)` — remove chave (idempotente).
  - `boolean hasApiKey(ProviderId providerId)` — verifica existência sem precisar descriptografar.
- Exceções não checadas: `PersistenceException` e `SecretStoreException` (nunca expõem plaintext de segredos em mensagens ou logs).

### 3.4 Schema SQLite (Migration V1)
- Toda conexão habilita `PRAGMA foreign_keys = ON;`, `PRAGMA busy_timeout = 5000;` e (em banco em arquivo) `PRAGMA journal_mode = WAL;`.
- Tabela de controle `schema_migrations (version INTEGER PRIMARY KEY, description TEXT NOT NULL, applied_at INTEGER NOT NULL)`.
- Migration V1 cria todas as tabelas do schema v1 de `docs/architecture.md`:
  - `settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)`
  - `secrets (provider_id TEXT PRIMARY KEY, encrypted_value TEXT NOT NULL, updated_at INTEGER NOT NULL)`
  - `profiles (id BLOB PRIMARY KEY CHECK(length(id) = 16), name, icon, color, personality, instruction, sort_order, created_at, updated_at)`
  - `conversations (id BLOB PRIMARY KEY CHECK(length(id) = 16), profile_id BLOB REFERENCES profiles(id) ON DELETE SET NULL CHECK(profile_id IS NULL OR length(profile_id) = 16), profile_name, provider_id, model_id, image_path, is_favorite, created_at, expires_at)`
  - `messages (id BLOB PRIMARY KEY CHECK(length(id) = 16), conversation_id BLOB NOT NULL REFERENCES conversations(id) ON DELETE CASCADE CHECK(length(conversation_id) = 16), role, content, seq, created_at)`
  - Índices: `idx_conversations_expiry`, `idx_messages_conversation`.
- Todas as queries usam estritamente `PreparedStatement` parametrizado.

### 3.5 `ProfileService` (`io.github.instantask.application`)
Dependências via construtor: `ProfileRepository`, `SettingsRepository`, `UuidV7Generator`, `Clock`.
- `void seedDefaultsIfFirstRun(AppLocale initialLocale, Supplier<List<ProfileDraft>> defaultDraftsSupplier)`:
  - Verifica flag `seed.profiles.initialized` em `SettingsRepository`.
  - Se já for `"true"`, não faz nada (garantindo que se o usuário apagar todos os perfis e reiniciar, eles não sejam recriados).
  - Na primeira execução: se `profileRepository.count() == 0`, cria os 3 perfis fornecidos com `sortOrder` `0, 1, 2`, define o 1º como `activeProfileId` nas configurações e grava `seed.profiles.initialized = "true"`.
- `List<Profile> listProfiles()`
- `Optional<Profile> findById(UUID id)`
- `Optional<Profile> getActiveProfile(AppLocale fallbackLocale)`
- `void setActiveProfile(UUID profileId, AppLocale fallbackLocale)` — valida que o perfil existe; lança `IllegalArgumentException` caso contrário.
- `Profile createProfile(ProfileDraft draft, AppLocale fallbackLocale)`:
  - Gera UUID v7, usa `sortOrder = count`, `createdAt = updatedAt = clock.instant()`.
  - Se não houver `activeProfileId` definido (ou apontar para perfil inexistente), define automaticamente o novo perfil como ativo.
- `Profile updateProfile(UUID id, ProfileDraft draft)`:
  - Atualiza os campos editáveis preservando `id`, `sortOrder` e `createdAt`, atualizando `updatedAt = clock.instant()`.
  - Lança `IllegalArgumentException` se o perfil não existir.
- `void reorderProfiles(List<UUID> orderedIds)`:
  - Valida que `orderedIds` contém exatamente o conjunto atual de IDs (sem nulos, duplicados, faltantes ou desconhecidos) e persiste a nova ordem.
- `Optional<UUID> deleteProfile(UUID id, AppLocale fallbackLocale)` — implementa **RF01**:
  - Se `id` não existir na lista atual, não altera nada e retorna o `activeProfileId` atual.
  - Remove o perfil e compacta `sortOrder` dos remanescentes (`0..m-1`).
  - Se o perfil excluído era o `activeProfileId`:
    - Se não restar nenhum perfil (`m == 0`) → `activeProfileId = null`.
    - Se `indexExcluido < m` → seleciona `remanescentes.get(indexExcluido).id()` (perfil que assumiu a mesma posição).
    - Caso contrário (era o último da lista) → seleciona `remanescentes.get(m - 1).id()` (perfil anterior).
  - Se o perfil excluído não era o ativo, mantém `activeProfileId` inalterado.
  - Retorna `Optional.ofNullable(novoActiveProfileId)`.

### 3.6 `DpapiSecretStore` & `WindowsDpapiDataProtector` (`io.github.instantask.infrastructure.win32`)
- `DataProtector`: interface com `byte[] protect(byte[] plaintext)` e `byte[] unprotect(byte[] ciphertext)`.
- `WindowsDpapiDataProtector`: delega para `Crypt32Util.cryptProtectData` / `Crypt32Util.cryptUnprotectData` (JNA `jna-platform`), escopo do usuário Windows atual.
- `DpapiSecretStore`:
  - Recebe `SqliteDatabase`, `DataProtector` e `Clock`.
  - Armazena na tabela `secrets` o blob criptografado em Base64 (`Base64.getEncoder()`), nunca texto puro.
  - Em `saveApiKey`: rejeita `providerId == null` ou `apiKey` nulo/em branco; faz `trim()` antes de criptografar.
  - Em `getApiKey`: decodifica Base64 e chama `unprotect`; se Base64 ou DPAPI falharem, lança `SecretStoreException` sem incluir dados sensíveis na mensagem.

### 3.7 Perfis Iniciais (i18n)
Os 3 perfis de exemplo definidos no PRD são fornecidos por `messages_pt_BR.properties` e `messages_en.properties`:
1. **Professor de Inglês** / **English Tutor** (`BOOK`, `#4B7BF5`)
2. **Explicar Código** / **Explain Code** (`CODE`, `#3FB978`)
3. **Tradutor** / **Translator** (`LANGUAGES`, `#2AA198`)

---

## 4. Casos de Borda e Tratamento de Erros

1. **UUID v7 no mesmo milissegundo / relógio fixo:** gerar 5.000 UUIDs consecutivos com `Clock.fixed(...)` deve manter `version == 7`, `variant == 2`, unicidade total e ordenação binária crescente estrita (incluindo rollover do contador de 12 bits).
2. **`UuidBytes` inválido:** `toBytes(null)` lança `NullPointerException`; `fromBytes(null)` lança `NullPointerException`; `fromBytes` com tamanho `!= 16` (ex.: 0, 15, 17) lança `IllegalArgumentException`.
3. **Constraints SQLite `BLOB(16)`:** tentar inserir `id` com tamanho diferente de 16 bytes em `profiles`, `conversations` ou `messages` falha com `SQLException` (`CHECK constraint failed`).
4. **Integridade referencial (`PRAGMA foreign_keys = ON`):**
   - Excluir um perfil referenciado por uma conversa em `conversations` **preserva** a conversa e define `conversations.profile_id = NULL` (`ON DELETE SET NULL`).
   - Excluir uma conversa remove automaticamente suas mensagens em `messages` (`ON DELETE CASCADE`).
   - Inserir mensagem para `conversation_id` inexistente falha por violação de FK.
5. **Idempotência de migrations:** executar `DatabaseMigrator.migrate(...)` múltiplas vezes no mesmo banco não falha nem duplica registros em `schema_migrations`.
6. **Idempotência de seed e exclusão total:** após seed na 1ª execução, se o usuário excluir todos os 3 perfis e reiniciar o app, `seedDefaultsIfFirstRun` **não** recria os perfis.
7. **Re-seleção do perfil ativo (RF01):**
   - Excluir ativo no início (índice 0 de `[A, B, C]`) → seleciona `B` (novo índice 0).
   - Excluir ativo no meio (índice 1 de `[A, B, C]`) → seleciona `C` (novo índice 1).
   - Excluir ativo no fim (índice 2 de `[A, B, C]`) → seleciona `B` (anterior).
   - Excluir único perfil restante (`[A]`) → `activeProfileId == null`.
   - Excluir perfil não ativo → `activeProfileId` permanece inalterado.
8. **Validação de `Profile` / `ProfileDraft`:** rejeita `name` em branco ou > 80 chars, `instruction` em branco ou > 4000 chars, `color` fora do padrão `#RRGGBB`, `sortOrder < 0`; aceita `personality` nula ou vazia (normalizando para `""`).
9. **Validação de `AppSettings`:** rejeita `historyRetentionDays < 1` ou `> 365`, hotkeys em branco; preserva modelos distintos por provedor (`OPENAI` e `OPENROUTER` independentes) e permite limpar modelo (`""`/`null`).
10. **DPAPI & segurança:**
    - Valor persistido na coluna `secrets.encrypted_value` nunca contém a API Key em texto puro.
    - Chaves de `OPENAI` e `OPENROUTER` são independentes (salvar/atualizar/excluir uma não afeta a outra).
    - Ciphertext corrompido ou Base64 inválido no banco gera `SecretStoreException` sem vazar payload.
    - Round-trip real no Windows valida criptografia/descriptografia via `Crypt32Util` (`@EnabledOnOs(OS.WINDOWS)`).

---

## 5. Critérios de Aceite

- [x] `UuidV7Generator` e `UuidBytes` validados unitariamente (RFC 9562 versão/variante, monotonicidade sob `Clock` fixo, rollover, round-trip 16 bytes).
- [x] Modelos `ProviderId`, `WheelMode`, `ProfileIcon`, `ProfileDraft`, `Profile` e `AppSettings` validados unitariamente (invariantes e normalizações).
- [x] Migrations SQLite + `SqliteSettingsRepository` + `SqliteProfileRepository` validados em testes de integração SQLite reais (`:memory:` e `@TempDir`), incluindo `BLOB(16)`, `PRAGMA foreign_keys = ON`, `ON DELETE SET NULL`, `ON DELETE CASCADE`, WAL em arquivo e idempotência.
- [x] `DpapiSecretStore` validado com teste unitário/integração de armazenamento e erro + round-trip real com `WindowsDpapiDataProtector` no Windows (`@EnabledOnOs(OS.WINDOWS)`).
- [x] `ProfileService` validado unitariamente (e integrado com SQLite) em todos os cenários de CRUD, reordenação, seed único de 1ª execução e regra de re-seleção do perfil ativo (RF01).
- [x] Bundles `messages_pt_BR.properties` e `messages_en.properties` contêm todas as chaves dos 3 perfis iniciais com paridade 100%.
- [x] `AppContext` integrado com a camada de persistência e `.\gradlew.bat check` passa 100% verde sem regressões.
