# InstantAsk — Padrões de Desenvolvimento (Coding Standards)

Guia objetivo de design, estilo e organização para manter o código Java 21 + JavaFX uniforme, legível, fácil de testar e simples de evoluir ao longo de todas as tasks.

---

## 1. Arquitetura e Fronteiras

- **Injeção de Dependência por construtor (manual):**
  - Toda dependência entra explicitamente pelo construtor.
  - Um único *Composition Root* (`AppContext` em `io.github.instantask.app`) instancia e conecta adaptadores, repositórios, serviços e ViewModels.
  - **Proibido** usar Singletons estáticos globais (`getInstance()`) ou estado mutável estático — isso mantém startup rápido, baixa RAM e testabilidade total.
- **MVVM leve na camada JavaFX (`View` + `ViewModel`):**
  - `ViewModel`: concentra estado observável, validações e ações de cada tela/overlay em Java puro (testável unitariamente sem inicializar o toolkit JavaFX).
  - `View`: responsável apenas por layout, CSS, bindings e delegação de eventos para o `ViewModel`. Nunca executa regras de negócio, SQL ou chamadas HTTP.
- **Anti-*over-engineering* (YAGNI):**
  - Interfaces existem **apenas** em portas de fronteira (`domain/port`: `AiProvider`, `SecretStore`, repositórios, serviços Win32, `UiDispatcher`) ou onde há variação real de implementação.
  - Regras puras do domínio (`BubblePositioner`, `RadialWheelCalculator`, `OpenAiVisionModelFilter`) são classes diretas — evite pares redundantes `FooService` + `FooServiceImpl`.

---

## 2. Java 21 Idiomático

- **Imutabilidade por padrão (`record`):**
  - Modelos de domínio, eventos e objetos de valor (`Profile`, `Conversation`, `Message`, `ScreenRegion`, `HotkeyCombination`, `AiModelInfo`) devem ser `record` imutáveis.
  - Validar invariantes no *compact constructor* (`Objects.requireNonNull`, strings obrigatórias não vazias, limites numéricos) para falhar cedo em estados inválidos.
- **Estados explícitos com `sealed interface`:**
  - Use `sealed interface` para fluxos com estados finitos (ex.: eventos de streaming `Delta | Completed | Failed`, resultado de captura `Captured | Cancelled`) e `switch` exaustivo para que o compilador cobre todos os casos.
- **`Optional` apenas em retornos:**
  - Use `Optional<T>` em métodos de busca cujo resultado pode não existir (`findById`, `getSecret`). Não use `Optional` em parâmetros de métodos nem em campos de classes/records.
- **Tempo injetável (`java.time.Clock`):**
  - Nunca chame `Instant.now()` ou `System.currentTimeMillis()` diretamente dentro de regras que dependem de tempo (expiração de histórico, geração de UUID v7, timestamps de auditoria). Receba `Clock` por construtor para testes 100% determinísticos.

---

## 3. Concorrência e Threading (JavaFX)

- **UI Thread sempre livre:**
  - A JavaFX Application Thread executa **apenas** atualizações visuais e eventos de UI.
  - Chamadas HTTP/SSE, queries SQLite, escrita/compressão JPEG e chamadas Win32 bloqueantes rodam em *background* (Virtual Threads / executors dedicados).
- **Retorno à UI desacoplado (`UiDispatcher`):**
  - Classes de aplicação/ViewModel recebem um `UiDispatcher` (interface funcional simples com `dispatch(Runnable)`).
  - Em produção, delega para `Platform.runLater(...)`; nos testes unitários, executa sincronamente na thread atual — evitando testes lentos ou *flaky* com `Thread.sleep`.
- **Cancelamento limpo:**
  - Streams HTTP, polling `GetAsyncKeyState` da roda radial e agendadores de limpeza devem sempre expor mecanismo explícito de cancelamento/fechamento (`AutoCloseable` ou handle dedicado) liberado no encerramento do app.

---

## 4. Validação de Entradas, Segurança Defensiva e Erros

- **Validação e saneamento de entrada:**
  - Toda entrada de texto do usuário passa por normalização (`trim()`) e validação de obrigatoriedade e limites razoáveis de tamanho/faixa nos `record` de domínio e `ViewModel` (rejeitando strings em branco em campos obrigatórios e valores fora de faixa).
- **Segurança defensiva:**
  - Queries SQLite **sempre** via `PreparedStatement` parametrizado (nunca concatenação de SQL).
  - Caminhos de arquivo derivados de dados (ex.: imagens do histórico) sempre normalizados e validados dentro do diretório esperado (anti *path traversal*).
  - Links no Markdown restritos a `http://` / `https://`; HTML bruto da resposta da IA nunca é executado nem renderizado como HTML.
- **Exceções de domínio tipadas:**
  - Categorize falhas previsíveis em tipos claros (ex.: `AiProviderException` com `ErrorCode`: `UNAUTHORIZED`, `RATE_LIMITED`, `NETWORK_ERROR`, `UNSUPPORTED_VISION`, `INVALID_RESPONSE`) para permitir mensagens i18n precisas na UI.
- **Nunca silenciar exceções:**
  - Proibido `catch (Exception e) {}` vazio. Ou trate adequadamente, ou propague, ou registre log estruturado com contexto útil.
- **Segurança em logs e erros na UI:**
  - Nunca logar ou expor na UI API Keys, cabeçalhos `Authorization`, conteúdo de credenciais DPAPI ou payloads base64 inteiros de imagens; sanitizar mensagens de erro HTTP antes de registrar/exibir.

---

## 5. Legibilidade, Nomenclatura e Git

- **Idioma no código:**
  - **100% inglês** para pacotes, classes, métodos, variáveis, exceções e comentários técnicos (padrão open-source no GitHub).
  - **100% externalizado em i18n** (`messages_pt_BR.properties` e `messages_en.properties`) para qualquer texto visível ao usuário.
  - **Mensagens de commit:** prefixo Conventional Commits (`<type>(<scope>)`) em inglês, com **resumo e corpo em português**.
- **Coesão e tamanho:**
  - Uma responsabilidade clara por classe/método; prefira nomes autoexplicativos e extração de métodos privados bem nomeados em vez de blocos longos ou comentários que repetem o óbvio.
  - Comentários devem explicar o **"porquê"** (decisões sutis de Win32, DPI, clamping, concorrência), não o "o quê".
- **Git, Branches e Conventional Commits:**
  - **1 branch por task:** ao iniciar uma task SDD, criar uma branch a partir da `main` no formato `feat/task-NNN-<slug>` (ex.: `feat/task-001-project-foundation`; para bugfixes avulsos pós-v1 usar `fix/<slug>`).
  - **Formato das mensagens (Conventional Commits 1.0, resumo e corpo em português):**
    ```text
    <type>(<scope>): <resumo curto no imperativo em português>

    [corpo opcional em português explicando o PORQUÊ, não o QUÊ]
    ```
    - Tipos e escopos em inglês; resumo e corpo em **português**, modo imperativo (`adicionar`, `implementar`, `corrigir`, `extrair`), minúsculo após `:`, sem ponto final, máximo ~72 caracteres.
    - Referenciar tasks como `task NNN` (nunca `#NNN`, para não conflitar com Issues/PRs do GitHub).
    - **Tipos:** `feat`, `fix`, `test`, `refactor`, `docs`, `build`, `ci`, `chore`.
    - **Escopos padrão:** `planning`, `spec`, `roadmap`, `build`, `i18n`, `persistence`, `dpapi`, `ai`, `capture`, `hotkey`, `tray`, `markdown`, `bubble`, `wheel`, `history`, `settings`, `packaging`, `ci`.
  - **Cadência de commits (marcos verdes atômicos):**
    1. **Spec aprovada:** `docs(spec): adicionar spec e plan da task NNN ...` antes de escrever código de produção.
    2. **A cada sub-bloco coeso em Green + Refactor + `test-review`:** `feat(<scope>): ...` (ou `refactor`/`test`/`fix`) contendo código + testes verdes daquele marco. **Nunca commitar na fase Red nem código quebrado.**
    3. **Task concluída (após `.\gradlew.bat check` verde):** marcar `[x]` em `docs/roadmap.md` e finalizar com `docs(roadmap): marcar task NNN como concluída`.
  - **Automação segura pelo agente:** o agente executa `git commit` localmente nos marcos verdes da branch da task, mas **nunca** executa `git push` nem merge automático na `main` sem autorização explícita do usuário.
