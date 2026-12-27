# InstantAsk — Roadmap de Tasks (SDD + TDD)

O desenvolvimento é dividido em **11 tasks incrementais**, ordenadas por dependência. Antes de iniciar o código de cada task, criaremos sua pasta `docs/specs/NNN-<slug>/` com `spec.md` e `plan.md`.

---

## Visão Geral das Fases

```mermaid
flowchart LR
    T1[001 Fundação] --> T2[002 Persistência & DPAPI]
    T1 --> T3[003 Cliente IA Streaming]
    T1 --> T4[004 Captura Multi-DPI]
    T1 --> T5[005 Hotkeys & Tray]
    T2 --> T6[006 Sessão & Markdown]
    T3 --> T6
    T4 --> T7[007 Balão Flutuante]
    T6 --> T7
    T2 --> T8[008 Roda Radial]
    T5 --> T8
    T2 --> T9[009 Histórico & Expiração]
    T7 --> T9
    T8 --> T10[010 Janela Principal & Onboarding]
    T9 --> T10
    T10 --> T11[011 Empacotamento & Release]
```

---

## Progresso das Tasks

- [x] **Task 001** — Fundação do Projeto, Build Gradle, i18n e Tema Base
- [ ] **Task 002** — Persistência Local (SQLite), Perfis, Configurações e DPAPI
- [ ] **Task 003** — Cliente de IA com Streaming (OpenAI + OpenRouter) e Catálogo Dinâmico de Modelos
- [ ] **Task 004** — Captura de Tela Multi-Monitor & DPI
- [ ] **Task 005** — Hotkeys Globais, Instância Única & System Tray (Segundo Plano)
- [ ] **Task 006** — Motor de Conversa por Balão & Renderizador Markdown JavaFX
- [ ] **Task 007** — Balão Flutuante Completo & Orquestração da Captura
- [ ] **Task 008** — Roda de Seleção Rápida de Perfis (Estilo Jogo)
- [ ] **Task 009** — Histórico Local com Imagens, Expiração Automática e Favoritos
- [ ] **Task 010** — Janela Principal (Perfis, IA, Atalhos, Histórico) & Onboarding
- [ ] **Task 011** — Empacotamento Windows (`.exe`/`.msi`), CI e Documentação Open-Source

---

## Lista de Tasks

### Task 001 — Fundação do Projeto, Build Gradle, i18n e Tema Base
- **Escopo:** Inicializar projeto Gradle (Kotlin DSL) com Java 21 + JavaFX 21, estrutura de pacotes limpa, `I18nService` (PT-BR + EN), base CSS do Dark Mode dev-first e setup de JUnit 5 / AssertJ / Mockito.
- **Testes:** Testes unitários de resolução de idioma/chaves `I18nService` (incluindo fallback) e verificação de build verde (`./gradlew check`).
- **Critério de conclusão:** App JavaFX mínimo sobe sem erros e `./gradlew check` passa.

### Task 002 — Persistência Local (SQLite), Perfis, Configurações e DPAPI
- **Escopo:** Gerador **UUID v7** (RFC 9562) e conversão `BLOB` 16 bytes (`UuidBytes`), migrations SQLite com `PRAGMA foreign_keys = ON` e `ON DELETE SET NULL`, `SettingsRepository`, `ProfileRepository` (incluindo seed inicial dos 3 perfis de exemplo na primeira execução), `SecretStore` com implementação Windows DPAPI (JNA) para API Keys por provedor.
- **Testes:** Unitários do gerador UUID v7 (bits de versão/variante RFC 9562, monotonicidade temporal, round-trip `UUID ↔ byte[16]`), integração SQLite real (`@TempDir` / `:memory:`) validando constraints `BLOB(16)`, `ON DELETE SET NULL` e idempotência de migrations/seed, além de round-trip real do DPAPI no Windows (`@EnabledOnOs(OS.WINDOWS)`).
- **Critério de conclusão:** Perfis, configurações e chaves criptografadas persistem e carregam corretamente.

### Task 003 — Cliente de IA com Streaming (OpenAI + OpenRouter) e Catálogo Dinâmico de Modelos
- **Escopo:** Contrato `AiProvider`, implementação `OpenAiCompatibleProvider` via `java.net.http.HttpClient` com payload multimodal (Base64) + turnos de follow-up + streaming SSE cancelável; busca dinâmica de modelos em **ambos** os provedores (`GET /v1/models` na OpenAI com filtro de modelos chat com visão + `GET /api/v1/models` no OpenRouter filtrando entrada de imagem).
- **Testes:** Integração HTTP com servidor mock local (chunks SSE fragmentados, cancelamento, erros 401/429/500/timeout, filtragem de modelos com e sem visão tanto no JSON da OpenAI quanto no do OpenRouter) + testes unitários do filtro de modelos OpenAI.
- **Critério de conclusão:** Streaming e listagem dinâmica de modelos 100% validados contra servidor mock.

### Task 004 — Captura de Tela Multi-Monitor & DPI
- **Escopo:** `ScreenCaptureService`, cálculo puro de conversão lógico↔físico para múltiplos monitores com escalas mistas e coordenadas negativas, overlay translúcido (1 `Stage` por monitor) com retângulo de seleção, pill de dimensões/perfil ativo, cancelamento por `Esc`/clique direito e descarte de cliques acidentais (< 10px).
- **Testes:** Unitários exaustivos de mapeamento de coordenadas multi-monitor/DPI misto e validação de retângulo + integração de recorte em imagem sintética.
- **Critério de conclusão:** Seleção em qualquer monitor/escala produz recorte exato em pixels reais.

### Task 005 — Hotkeys Globais, Instância Única & System Tray (Segundo Plano)
- **Escopo:** `Win32HotkeyService` com thread dedicada (`RegisterHotKey` via JNA), parser/validador de combinações de teclas, pausa/retomada de atalhos, `SystemTrayManager` (minimizar ao fechar, menu da bandeja), **instância única (*single-instance lock*)** e `Win32StartupManager` (Iniciar com o Windows via `HKCU\...\Run`).
- **Testes:** Unitários do parser/validador de atalhos e estado de pausa + testes de integração isolados para lock de instância única (`@TempDir`), registro/liberação de atalhos e leitura/escrita de startup.
- **Critério de conclusão:** App permanece ativo na bandeja ao fechar e responde aos atalhos globais.

### Task 006 — Motor de Conversa por Balão & Renderizador Markdown JavaFX
- **Escopo:** `BubbleConversationSession` (isolamento total entre prints, manutenção de contexto em follow-ups, cancelamento de stream em andamento) e `MarkdownToFxRenderer` (`flexmark-java` → nós JavaFX nativos: títulos, parágrafos, negrito/itálico, listas, citações, inline code e blocos de código com botão copiar).
- **Testes:** Unitários da máquina de estados da sessão (garantindo isolamento entre sessões e preservação dentro da mesma) e testes de árvore de nós do renderizador Markdown (incluindo Markdown incompleto típico de streaming).
- **Critério de conclusão:** Sessão e renderização Markdown testadas de ponta a ponta sem depender de janela aberta.

### Task 007 — Balão Flutuante Completo & Orquestração da Captura
- **Escopo:** `BubblePositioner` (posicionamento próximo à captura + clamping em `visualBounds`), `FloatingBubbleStage` (arrastável, substituição automática ao novo print, Pin padrão + configuração fechar ao clicar fora, streaming throttled, input texto plano de follow-up, botões Copiar/Favoritar/Pin/Fechar) e `CaptureOrchestrator` conectando Hotkey → Captura → IA → Balão.
- **Testes:** Unitários exaustivos do `BubblePositioner` (todos os cantos, multi-monitor, taskbar) e do `CaptureOrchestrator` (substituição de balão aberto, cancelamento, erro sem API Key).
- **Critério de conclusão:** Fluxo completo Hotkey → Print → Resposta streaming + Follow-up funcionando no Windows.

### Task 008 — Roda de Seleção Rápida de Perfis (Estilo Jogo)
- **Escopo:** `RadialWheelCalculator` (setores angulares na ordem configurada dos perfis, deadzone central, paginação de 8 em 8 via scroll e clamping de posição nas bordas do monitor), `RadialWheelOverlay` posicionado no cursor sem sair da tela, modo **Segurar e Soltar** (`GetAsyncKeyState` polling apenas enquanto aberta) e modo **Apertar e Clicar** configurável, persistência do perfil ativo.
- **Testes:** Unitários rigorosos de geometria angular (1 a 8 fatias, ordenação, ângulos de borda, deadzone, clamping em cantos/bordas da tela, paginação página 1/2/3 e scroll wrap/clamp) e máquina de estados dos dois modos de interação.
- **Critério de conclusão:** Troca rápida de perfil via `Alt + Q` fluida nos dois modos, respeitando a ordem dos perfis e limites da tela, refletida imediatamente na próxima captura.

### Task 009 — Histórico Local com Imagens, Expiração Automática e Favoritos
- **Escopo:** `HistoryRepository`, `JpegImageStorage` (compressão JPEG em `%APPDATA%\InstantAsk\history\images\`), integração do salvamento automático de sessões/follow-ups e toggle de favorito no balão, `HistoryCleanupService` (expiração configurável padrão 14 dias, proteção absoluta de favoritos, remoção de arquivos `.jpg` órfãos, limpeza manual de não favoritados).
- **Testes:** Integração SQLite + `@TempDir` com `Clock` injetável (testando exato limite de 14 dias, alteração do prazo, preservação de favoritos e remoção física dos arquivos no disco).
- **Critério de conclusão:** Histórico persistido, expiração determinística e espaço em disco controlado.

### Task 010 — Janela Principal (Perfis, IA, Atalhos, Histórico) & Onboarding
- **Escopo:** Interface completa com sidebar dev-first: CRUD completo de perfis (criar, editar, excluir e **reordenar** — refletindo diretamente na roda radial — com nome, ícone, cor, personalidade, instrução), configuração de provedor/API Key e **seletor unificado de modelo** (lista dinâmica pesquisável + opção de selecionar o nome digitado no próprio campo, comum a todos os provedores), gravador de hotkeys e preferências gerais (modo da roda, pin padrão, idioma PT-BR/EN, iniciar com Windows, retenção/salvar imagem), visualizador somente leitura do histórico (print + conversa + copiar + favoritar + excluir) e onboarding na primeira execução.
- **Testes:** Testes unitários dos ViewModels/validadores de formulário (perfil inválido, chave vazia, conflito de hotkey, filtro de busca + opção de modelo customizado digitado, filtro de histórico) + verificação de i18n completo.
- **Critério de conclusão:** Todas as funcionalidades acessíveis e configuráveis pela UI em PT-BR e EN.

### Task 011 — Empacotamento Windows (`.exe`/`.msi`), CI e Documentação Open-Source
- **Escopo:** Configuração `jlink` + `jpackage` (instalador `.msi` com ícone customizado), GitHub Actions workflow (`./gradlew check` em PRs), `README.md`, `LICENSE`, `CONTRIBUTING.md` e checklist final de validação no Windows.
- **Testes:** Execução integral da suíte + validação da geração do instalador `.msi` e smoke test em ambiente limpo.
- **Critério de conclusão:** Instalador Windows funcional gerado e repositório pronto para publicação open-source.
