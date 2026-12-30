# Plan 002 — Persistência Local (SQLite), Perfis, Configurações e DPAPI

## 1. Estratégia de Implementação (SDD + TDD)

Seguiremos estritamente o ciclo **Red → Green → Refactor** por bloco funcional, começando pela adição das dependências Gradle (`sqlite-jdbc`, `jna`, `jna-platform`), seguindo do núcleo de domínio puro (unitários rápidos), depois persistência SQLite real (`:memory:` e `@TempDir`), depois DPAPI Windows e `ProfileService`, finalizando com a integração em `AppContext` e validação completa via `.\gradlew.bat check`.

---

## 2. Mapeamento de Requisitos → Tipo de Teste

| Requisito / Comportamento | Tipo de Teste | Classe de Teste |
|---|---|---|
| `UuidV7Generator` (bits versão 7, variante RFC 9562, timestamp embutido, monotonicidade sob `Clock` fixo, rollover de 12 bits) e `UuidBytes` (round-trip big-endian, rejeição de null/tamanho != 16) | Unitário puro | `io.github.instantask.domain.service.UuidV7Test` |
| Modelos de domínio (`ProviderId`, `WheelMode`, `ProfileIcon`, `ProfileDraft`, `Profile`, `AppSettings` — defaults, validação de faixas, hex `#RRGGBB`, personalidade vazia permitida, modelos independentes por provedor) | Unitário puro | `io.github.instantask.domain.model.DomainModelsTest` |
| `SqliteDatabase` & `DatabaseMigrator` (WAL em arquivo, `PRAGMA foreign_keys = ON`, constraints `BLOB(16)`, `ON DELETE SET NULL` em `conversations.profile_id`, `ON DELETE CASCADE` em `messages`, idempotência das migrations) | Integração SQLite real (`:memory:` e `@TempDir`) | `io.github.instantask.infrastructure.persistence.SqliteDatabaseMigrationTest` |
| `SqliteSettingsRepository` (defaults na primeira leitura, round-trip completo de `AppSettings`, modelos independentes por provedor, limpeza de modelo/`activeProfileId`, metadados raw, fallback seguro em valores corrompidos) | Integração SQLite real (`:memory:` e `@TempDir`) | `io.github.instantask.infrastructure.persistence.SqliteSettingsRepositoryTest` |
| `SqliteProfileRepository` (CRUD, ordenação por `sort_order`, upsert, exclusão, `updateSortOrders` transacional, armazenamento em `BLOB` 16 bytes, preservação de conversa via `ON DELETE SET NULL`) | Integração SQLite real (`:memory:` e `@TempDir`) | `io.github.instantask.infrastructure.persistence.SqliteProfileRepositoryTest` |
| `DpapiSecretStore` (persistência isolada por provedor, ciphertext nunca em texto puro na tabela `secrets`, atualização, exclusão idempotente, erro em Base64/ciphertext corrompido, rejeição de chave vazia) | Integração SQLite + `DataProtector` fake | `io.github.instantask.infrastructure.win32.DpapiSecretStoreTest` |
| `WindowsDpapiDataProtector` + `DpapiSecretStore` (round-trip real Windows DPAPI com `CryptProtectData`/`CryptUnprotectData`, verificação de ciphertext != plaintext, suporte a UTF-8 e falha ao descriptografar bytes corrompidos) | Integração OS-conditional (`@EnabledOnOs(OS.WINDOWS)`) | `io.github.instantask.infrastructure.win32.WindowsDpapiIntegrationTest` |
| `ProfileService` (seed único de 1ª execução, não recriar após apagar todos, CRUD, reordenação validada, regra RF01 de re-seleção do perfil ativo ao excluir início/meio/fim/último/não-ativo) | Unitário puro + Integração SQLite real | `io.github.instantask.application.ProfileServiceTest` |
| Paridade i18n dos 3 perfis de exemplo (`messages_pt_BR.properties` e `messages_en.properties`) e wiring completo de `AppContext` em `@TempDir` | Unitário + Integração em `@TempDir` | `I18nServiceTest` + `AppContextTest` |

---

## 3. Passos Ordenados

### Passo 1 — Dependências Gradle (`build.gradle.kts`)
Adicionar:
- `org.xerial:sqlite-jdbc`
- `net.java.dev.jna:jna`
- `net.java.dev.jna:jna-platform`
Validar que a compilação existente continua verde.

### Passo 2 — `UuidV7Generator`, `UuidBytes` e Modelos de Domínio (TDD: Red → Green → Refactor)
1. **RED:** Escrever `UuidV7Test` e `DomainModelsTest` cobrindo todas as regras da spec. Confirmar falha.
2. **GREEN:** Implementar `UuidV7Generator`, `UuidBytes`, `ProviderId`, `WheelMode`, `ProfileIcon`, `ProfileDraft`, `Profile` e `AppSettings`.
3. **REFACTOR:** Revisar clareza, imutabilidade e mensagens de validação; confirmar testes verdes.

### Passo 3 — Portas, `SqliteDatabase`, `DatabaseMigrator` e Repositórios SQLite (TDD: Red → Green → Refactor)
1. Criar portas em `domain/port`: `ProfileRepository`, `SettingsRepository`, `SecretStore`, `PersistenceException`, `SecretStoreException`.
2. **RED:** Escrever `SqliteDatabaseMigrationTest`, `SqliteSettingsRepositoryTest` e `SqliteProfileRepositoryTest`. Confirmar falha.
3. **GREEN:** Implementar `AppPaths`, `SqliteDatabase`, `DatabaseMigrator`, `SqliteSettingsRepository` e `SqliteProfileRepository`.
4. **REFACTOR:** Revisar transações, `PreparedStatement` e fechamento de recursos; rodar toda a suíte de persistência.

### Passo 4 — `DpapiSecretStore`, `WindowsDpapiDataProtector` e `ProfileService` (TDD: Red → Green → Refactor)
1. **RED:** Escrever `DpapiSecretStoreTest`, `WindowsDpapiIntegrationTest` (`@EnabledOnOs(OS.WINDOWS)`) e `ProfileServiceTest`. Confirmar falha.
2. **GREEN:** Implementar `DataProtector`, `WindowsDpapiDataProtector`, `DpapiSecretStore` e `ProfileService`.
3. **REFACTOR:** Confirmar ausência total de logs de segredos e limpeza da regra RF01; rodar testes.

### Passo 5 — i18n dos Perfis Iniciais, `AppContext` e `InstantAskApp` (TDD: Red → Green → Refactor)
1. Adicionar chaves dos 3 perfis iniciais em `messages_pt_BR.properties` e `messages_en.properties`.
2. **RED:** Expandir `AppContextTest` para validar wiring completo em `@TempDir` (migrations, seed inicial no idioma detectado, persistência de configurações/perfis/segredos e fechamento idempotente do banco).
3. **GREEN:** Atualizar `AppContext` (com `createForDataDir(...)` e `createDefault()`) e persistir troca de idioma no `InstantAskApp`.
4. **REFACTOR:** Garantir zero dependência circular e fechamento limpo.

### Passo 6 — Regressão Completa e Atualização do Roadmap
1. Executar `.\gradlew.bat check` e confirmar 100% dos testes verdes (Task 001 + Task 002).
2. Marcar Task 002 como concluída (`[x]`) em `docs/roadmap.md`.

---

## 4. Arquivos Previstos

### Produção (`src/main/`)
- `build.gradle.kts` (atualizado)
- `src/main/java/io/github/instantask/domain/model/ProviderId.java`
- `src/main/java/io/github/instantask/domain/model/WheelMode.java`
- `src/main/java/io/github/instantask/domain/model/ProfileIcon.java`
- `src/main/java/io/github/instantask/domain/model/ProfileDraft.java`
- `src/main/java/io/github/instantask/domain/model/Profile.java`
- `src/main/java/io/github/instantask/domain/model/AppSettings.java`
- `src/main/java/io/github/instantask/domain/service/UuidV7Generator.java`
- `src/main/java/io/github/instantask/domain/service/UuidBytes.java`
- `src/main/java/io/github/instantask/domain/port/ProfileRepository.java`
- `src/main/java/io/github/instantask/domain/port/SettingsRepository.java`
- `src/main/java/io/github/instantask/domain/port/SecretStore.java`
- `src/main/java/io/github/instantask/domain/port/PersistenceException.java`
- `src/main/java/io/github/instantask/domain/port/SecretStoreException.java`
- `src/main/java/io/github/instantask/application/ProfileService.java`
- `src/main/java/io/github/instantask/infrastructure/persistence/AppPaths.java`
- `src/main/java/io/github/instantask/infrastructure/persistence/SqliteDatabase.java`
- `src/main/java/io/github/instantask/infrastructure/persistence/DatabaseMigrator.java`
- `src/main/java/io/github/instantask/infrastructure/persistence/SqliteSettingsRepository.java`
- `src/main/java/io/github/instantask/infrastructure/persistence/SqliteProfileRepository.java`
- `src/main/java/io/github/instantask/infrastructure/win32/DataProtector.java`
- `src/main/java/io/github/instantask/infrastructure/win32/WindowsDpapiDataProtector.java`
- `src/main/java/io/github/instantask/infrastructure/win32/DpapiSecretStore.java`
- `src/main/java/io/github/instantask/app/AppContext.java` (atualizado)
- `src/main/java/io/github/instantask/app/InstantAskApp.java` (atualizado)
- `src/main/resources/i18n/messages_pt_BR.properties` (atualizado)
- `src/main/resources/i18n/messages_en.properties` (atualizado)

### Testes (`src/test/`)
- `src/test/java/io/github/instantask/domain/service/UuidV7Test.java`
- `src/test/java/io/github/instantask/domain/model/DomainModelsTest.java`
- `src/test/java/io/github/instantask/infrastructure/persistence/SqliteDatabaseMigrationTest.java`
- `src/test/java/io/github/instantask/infrastructure/persistence/SqliteSettingsRepositoryTest.java`
- `src/test/java/io/github/instantask/infrastructure/persistence/SqliteProfileRepositoryTest.java`
- `src/test/java/io/github/instantask/infrastructure/win32/DpapiSecretStoreTest.java`
- `src/test/java/io/github/instantask/infrastructure/win32/WindowsDpapiIntegrationTest.java`
- `src/test/java/io/github/instantask/application/ProfileServiceTest.java`
- `src/test/java/io/github/instantask/app/AppContextTest.java` (atualizado)
