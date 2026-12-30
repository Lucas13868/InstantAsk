# InstantAsk — Arquitetura Técnica

## 1. Stack Tecnológica

| Camada | Tecnologia | Motivo da escolha |
|---|---|---|
| Linguagem | **Java 21 (LTS)** | Records, pattern matching, virtual threads, `java.net.http.HttpClient`. |
| Build & Empacotamento | **Gradle (Kotlin DSL)** | Plugins maduros para JavaFX (`org.openjfx.javafxplugin`) e `jlink`/`jpackage` (`org.beryx.jlink`), builds incrementais rápidos no ciclo TDD. |
| Interface Desktop | **JavaFX 21** | Janelas transparentes/borderless, CSS flexível, suporte a DPI, animações suaves para a roda radial e balão. |
| Integração Windows (Win32) | **JNA (`jna` + `jna-platform`)** | `RegisterHotKey`, `GetAsyncKeyState`, Windows DPAPI (`CryptProtectData`/`CryptUnprotectData`), registro de inicialização e captura precisa em DPI misto. |
| HTTP & Streaming | **`java.net.http.HttpClient`** | Nativo do JDK, suporte assíncrono a Server-Sent Events (SSE) sem dependências pesadas. |
| JSON | **Jackson (`jackson-databind`)** | Serialização/desserialização limpa com Java Records. |
| Markdown | **`flexmark-java`** | Parser CommonMark/GFM robusto para converter AST em nós JavaFX nativos (`TextFlow`, blocos de código, listas). |
| Banco Local | **SQLite (`sqlite-jdbc`)** | Zero configuração, confiável, transações ACID, fácil de testar em memória (`:memory:`). |
| Logging | **SLF4J + Logback** | Logs rotativos locais em `%APPDATA%\InstantAsk\logs\`, com sanitização para nunca logar API keys. |
| Testes | **JUnit 5 + AssertJ + Mockito + WireMock/MockWebServer** | Cobertura completa em unidade (domínio + ViewModels), integração HTTP/SQLite e árvore de nós JavaFX do Markdown (sem `TestFX`). |

---

## 2. Arquitetura em Camadas (Design Orientado a Testabilidade)

Para viabilizar **TDD rigoroso** em um app desktop (onde UI e Win32 normalmente dificultam testes), toda regra de negócio, geometria, fluxo de conversa, parser de SSE/Markdown e persistência fica isolada em camadas puras sem dependência direta de JavaFX ou JNA.

```mermaid
flowchart TB
    subgraph UI["Camada UI (JavaFX)"]
        SettingsView["Settings / Profiles / History Views"]
        CaptureOverlay["Capture Overlay (1 Stage por monitor)"]
        RadialWheel["Radial Profile Wheel"]
        BubbleView["Floating Response Bubble"]
        TrayBridge["System Tray Controller"]
    end

    subgraph App["Camada de Aplicação (Casos de Uso / Orquestração)"]
        CaptureFlow["CaptureOrchestrator"]
        BubbleSession["BubbleConversationSession"]
        WheelLogic["RadialWheelGeometry & State"]
        HistoryCleanup["HistoryCleanupService"]
        ModelCatalog["ModelCatalogService"]
    end

    subgraph Domain["Domínio & Portas (Interfaces Puras)"]
        AiProviderPort["AiProvider"]
        SecretStorePort["SecretStore"]
        HotkeyPort["GlobalHotkeyService"]
        ScreenPort["ScreenCaptureService"]
        RepoPorts["ProfileRepository / SettingsRepository / HistoryRepository"]
    end

    subgraph Infra["Infraestrutura (Adaptadores)"]
        OpenAiAdapter["OpenAiCompatibleProvider (OpenAI + OpenRouter)"]
        SqliteAdapter["SQLite Repositories + ImageStorage"]
        Win32Adapter["Win32 JNA (Hotkeys, DPAPI, Startup, Capture)"]
        MarkdownEngine["Flexmark -> JavaFX Node Builder"]
    end

    UI --> App
    App --> Domain
    Infra -. implementa .-> Domain
    BubbleView --> MarkdownEngine
```

---

## 3. Estrutura de Pacotes Proposta

Base package: `io.github.instantask` (ou o namespace do seu GitHub, ajustável na Task 001).

```text
src/
├── main/
│   ├── java/io/github/instantask/
│   │   ├── app/                  # Entrypoint, DI manual (AppContext), single-instance lock, ciclo de vida
│   │   ├── application/          # Casos de uso / orquestração: CaptureOrchestrator, BubbleConversationSession, HistoryCleanupService, ModelCatalogService
│   │   ├── domain/
│   │   │   ├── model/            # Records: Profile, AppSettings, Conversation, Message, ScreenRegion, AiModelInfo
│   │   │   ├── port/             # Interfaces: AiProvider, SecretStore, GlobalHotkeyService, ScreenCaptureService, UiDispatcher, Repositories
│   │   │   └── service/          # Regras puras: RadialWheelCalculator, BubblePositioner, OpenAiVisionModelFilter, UuidV7Generator
│   │   ├── infrastructure/
│   │   │   ├── ai/               # OpenAiCompatibleProvider, SseStreamParser, OpenRouterModelFetcher, OpenAiModelFetcher & Filter
│   │   │   ├── persistence/      # SqliteDatabase, Migrations, SQLite Repositories, JpegImageStorage
│   │   │   ├── win32/            # Win32HotkeyService, Win32KeyStatePoller, DpapiSecretStore, Win32StartupManager, Win32ScreenCapture
│   │   │   └── i18n/             # I18nService (ResourceBundle PT-BR / EN)
│   │   └── ui/
│   │       ├── theme/            # Constantes de tema e ícones SVG
│   │       ├── markdown/         # MarkdownToFxRenderer (flexmark -> JavaFX nodes)
│   │       ├── capture/          # MultiMonitorCaptureOverlay
│   │       ├── wheel/            # RadialWheelOverlay
│   │       ├── bubble/           # FloatingBubbleStage
│   │       ├── settings/         # MainWindow (Perfis, IA, Atalhos, Histórico)
│   │       └── tray/             # SystemTrayManager
│   └── resources/
│       ├── i18n/
│       │   ├── messages_en.properties
│       │   └── messages_pt_BR.properties
│       ├── css/
│       │   └── dark-theme.css
│       └── icons/
└── test/
    └── java/io/github/instantask/
        ├── domain/               # Testes unitários puros (rápidos, sem I/O)
        ├── infrastructure/       # Testes de integração (SQLite :memory:, HTTP mock server, DPAPI no Windows)
        └── ui/                   # Testes de ViewModel, renderizador Markdown e UI crítica
```

---

## 4. Decisões Técnicas Críticas

### 4.1 Abstração de Provedores de IA (`AiProvider`)
Tanto a **OpenAI** quanto o **OpenRouter** (e futuramente **Ollama** / **LM Studio**) falam o protocolo Chat Completions com visão e streaming SSE.

- **Interface `AiProvider`:**
  - `ProviderId id()` (`OPENAI`, `OPENROUTER`)
  - `CompletableFuture<List<AiModelInfo>> listVisionModels(String apiKey)`
  - `StreamHandle streamChat(ChatRequest request, StreamListener listener)`
- **Diferenças encapsuladas por configuração do provedor:**
  - **OpenAI:** `https://api.openai.com/v1/chat/completions`, lista dinâmica via `GET https://api.openai.com/v1/models` passando por um filtro determinístico de modelos chat com visão (exclui `whisper`, `tts`, `dall-e`, `gpt-image`, `embedding`, `moderation`, `realtime`, `audio`, `transcribe`, `gpt-3.5`, `o1-mini`, `o3-mini`, etc. e prioriza famílias multimodais ordenadas por data `created` desc).
  - **OpenRouter:** `https://openrouter.ai/api/v1/chat/completions`, headers `HTTP-Referer` e `X-Title`, lista dinâmica de `GET https://openrouter.ai/api/v1/models` filtrando entradas onde `architecture.input_modalities` contém `"image"` (com fallback para `architecture.modality` contendo `"image"`).
- **Seleção de modelo unificada:** todos os provedores (atuais e futuros) alimentam o mesmo componente pesquisável com suporte a ID customizado digitado no próprio campo.
- **Formato de contexto por balão (`ChatRequest`):**
  1. `system`: Personalidade do perfil ativo.
  2. `user` (turno 1): Instrução do perfil + imagem em `data:image/jpeg;base64,...`.
  3. `assistant` (turno 1): Resposta da IA.
  4. `user` / `assistant` (turnos N): Perguntas de acompanhamento em texto plano + respostas.
  - Ao iniciar um novo print, uma nova `BubbleConversationSession` é criada; nenhum contexto vaza entre prints.

### 4.2 Hotkeys Globais e Roda "Segurar e Soltar" (Win32)
- **Registro global:** Thread dedicada executando message loop Win32 (`RegisterHotKey` + `GetMessage` / `PostThreadMessage(WM_QUIT)`). Não usa global keylogger (`WH_KEYBOARD_LL`), evitando falsos positivos de antivírus e consumindo o atalho sem vazar teclas para o app em foco.
- **Modo "Segurar e Soltar" da Roda Radial:**
  - `WM_HOTKEY` dispara a abertura da roda na posição atual do cursor, com *clamping* automático dentro dos limites úteis do monitor para nunca cortar fora da tela (o cálculo angular das fatias usa sempre o centro efetivo da roda após o *clamping*, respeitando o `sort_order` dos perfis).
  - Somente enquanto a roda está visível, um agendador leve consulta `User32.GetAsyncKeyState(vk)` a cada ~15ms para verificar se a tecla principal ou o modificador do atalho foi solto.
  - No instante em que o usuário solta, a roda confirma a fatia sob o cursor (exceto se estiver na *deadzone* central) e encerra o polling imediatamente.
- **Modo "Apertar e Clicar":** A roda permanece aberta até um clique na fatia ou `Esc`/clique fora.

### 4.3 Captura Multi-Monitor e DPI Misto
- JavaFX `Screen.getScreens()` expõe os limites lógicos (`bounds`) e os fatores de escala (`outputScaleX`, `outputScaleY`) de cada monitor.
- Para evitar distorções de janela única esticada entre monitores com DPI diferentes (ex.: 100% + 150%), criamos **1 `Stage` borderless transparente por monitor**, alinhado exatamente aos `bounds` daquele monitor.
- Ao capturar a região selecionada, convertemos as coordenadas lógicas do monitor selecionado para pixels físicos usando o fator de escala daquele monitor e capturamos via **Win32 GDI `BitBlt`** (ou `Robot.createMultiResolutionScreenCapture` validado em DPI misto — definiremos o benchmark e fallback na spec da Task 004).

### 4.4 Posicionamento Inteligente do Balão Flutuante
- Um componente puro e 100% testável unitariamente (`BubblePositioner`) calcula `(x, y)` ideal do balão a partir de:
  - Retângulo da captura (`captureBounds`)
  - Área útil do monitor onde a captura terminou (`visualBounds`, excluindo barra de tarefas)
  - Dimensões do balão (`bubbleWidth`, `bubbleHeight`)
- Ordem de preferência: abaixo à direita → abaixo à esquerda → acima → lateral direita → lateral esquerda → centralizado com *clamping* dentro de `visualBounds`.

### 4.5 Segurança de Credenciais (Windows DPAPI)
- As API Keys são armazenadas por provedor (`openai`, `openrouter`) na tabela dedicada `secrets` do SQLite como blobs Base64 protegidos por `Crypt32Util.cryptProtectData(...)` (Windows DPAPI, escopo do usuário logado).
- Mesmo que alguém copie o diretório `%APPDATA%\InstantAsk\` para outra máquina/conta, as chaves são indecifráveis.
- Na camada de testes unitários, `SecretStore` é injetado por interface; no Windows, testes de integração validam o round-trip real do DPAPI.

### 4.6 Persistência Local (SQLite + Imagens em Disco)
Diretório de dados: `%APPDATA%\InstantAsk\`
- `instantask.db` (SQLite com `PRAGMA journal_mode = WAL;` e `PRAGMA foreign_keys = ON;` habilitados em toda conexão)
- `history\images\<conversation-uuid>.jpg` (JPEG comprimido, qualidade ~80%)
- `logs\instantask.log`

**Chaves Primárias — UUID v7 em `BLOB` (16 bytes):**
- Todos os identificadores de entidade (`profiles.id`, `conversations.id`, `messages.id`) usam **UUID v7 (RFC 9562)** gerado em Java (timestamp Unix de 48 bits em milissegundos + bits aleatórios monotônicos).
- Armazenados no SQLite como **`BLOB` de 16 bytes em big-endian** (em vez de `TEXT` de 36 bytes), evitando *page splitting* aleatório nos índices B-Tree, preservando ordenação cronológica binária e reduzindo o tamanho das páginas de índice.
- Conversão encapsulada em utilitário dedicado (`UuidBytes` via `ByteBuffer`), com validação `CHECK(length(...) = 16)` no próprio schema.

#### Schema SQLite (v1)

```sql
PRAGMA foreign_keys = ON;

CREATE TABLE settings (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

CREATE TABLE secrets (
    provider_id     TEXT PRIMARY KEY,
    encrypted_value TEXT NOT NULL,
    updated_at      INTEGER NOT NULL
);

CREATE TABLE profiles (
    id              BLOB PRIMARY KEY CHECK(length(id) = 16),
    name            TEXT NOT NULL,
    icon            TEXT NOT NULL,
    color           TEXT NOT NULL,
    personality     TEXT NOT NULL,
    instruction     TEXT NOT NULL,
    sort_order      INTEGER NOT NULL,
    created_at      INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL
);

CREATE TABLE conversations (
    id                  BLOB PRIMARY KEY CHECK(length(id) = 16),
    profile_id          BLOB REFERENCES profiles(id) ON DELETE SET NULL
                        CHECK(profile_id IS NULL OR length(profile_id) = 16),
    profile_name        TEXT NOT NULL,
    provider_id         TEXT NOT NULL,
    model_id            TEXT NOT NULL,
    image_path          TEXT,           -- NULL se usuário desativou salvar imagem
    is_favorite         INTEGER NOT NULL DEFAULT 0,
    created_at          INTEGER NOT NULL,
    expires_at          INTEGER NOT NULL
);

CREATE TABLE messages (
    id                  BLOB PRIMARY KEY CHECK(length(id) = 16),
    conversation_id     BLOB NOT NULL REFERENCES conversations(id) ON DELETE CASCADE
                        CHECK(length(conversation_id) = 16),
    role                TEXT NOT NULL,  -- 'USER' | 'ASSISTANT'
    content             TEXT NOT NULL,
    seq                 INTEGER NOT NULL,
    created_at          INTEGER NOT NULL
);

CREATE INDEX idx_conversations_expiry ON conversations(is_favorite, expires_at);
CREATE INDEX idx_messages_conversation ON messages(conversation_id, seq);
```

> **Nota:** `profile_id` usa `ON DELETE SET NULL` e `profile_name` é desnormalizado em `conversations` para que o histórico (especialmente favoritos) nunca seja perdido e continue legível caso o usuário edite ou exclua o perfil posteriormente.

### 4.7 Renderização de Markdown (JavaFX Nativo)
- `flexmark-java` gera a AST do texto recebido no streaming.
- O `MarkdownToFxRenderer` converte a AST em blocos JavaFX (`VBox` com `TextFlow` para parágrafos/títulos/listas/citações e caixas estilizadas com fonte monoespaçada + botão "Copiar" para blocos de código).
- Durante o streaming, as atualizações de UI são agrupadas (*throttled* a cada ~40–60ms via `Platform.runLater`) para manter 60 FPS sem travar a thread da UI mesmo em respostas longas.
- **Segurança de conteúdo:** HTML bruto retornado pela IA **nunca** é renderizado como HTML/script, e links clicáveis são restritos estritamente aos esquemas `http://` e `https://` (bloqueando `file://`, `cmd://`, `javascript:`, etc.).

### 4.8 Segurança, Instância Única e Resiliência Transversal
- **Instância única (*Single-Instance Lock*):** lock exclusivo no startup (ex.: `FileChannel.tryLock` em `%APPDATA%\InstantAsk\instantask.lock` ou Named Mutex Win32), evitando conflitos de `RegisterHotKey`, locks no SQLite e ícones duplicados na System Tray; uma segunda execução foca a instância já ativa e encerra limpa.
- **Persistência defensiva:** todas as queries SQLite usam `PreparedStatement` parametrizado; caminhos de imagem no histórico são validados para permanecer estritamente contidos em `%APPDATA%\InstantAsk\history\images\` (prevenção de *path traversal*).
- **Rede defensiva:** apenas HTTPS para OpenAI e OpenRouter, com timeouts explícitos de conexão e resposta; sanitização de erros/logs para nunca expor headers `Authorization` ou credenciais.
- **Normalização de imagem capturada:** capturas muito grandes (ex.: monitores 4K/ultrawide) são redimensionadas proporcionalmente para um teto seguro antes de codificar Base64 ou gravar JPEG, prevenindo `OutOfMemoryError`, rejeição de payload e gasto desnecessário de tokens.
- **Exclusividade de overlays:** captura de tela e roda radial são mutuamente exclusivas — abrir um fecha/cancela o outro e ignora reentrada duplicada.

---

## 5. Empacotamento e Distribuição

- Build local e CI: `./gradlew check` (compila + roda todos os testes).
- Distribuição Windows: `./gradlew jpackage` usando `org.beryx.jlink` gera:
  - Imagem runtime reduzida (`jlink`) contendo apenas os módulos JDK/JavaFX usados.
  - Instalador `.msi` (e opcionalmente `.exe` portátil) pronto para GitHub Releases.
