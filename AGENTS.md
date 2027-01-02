# AGENTS.md — InstantAsk

Guia operacional obrigatório para qualquer conversa/agente trabalhando neste repositório.

## 1. Sobre o Projeto

**InstantAsk** é um aplicativo desktop open-source para Windows (Java 21 LTS + JavaFX 21 + Gradle Kotlin DSL) que roda em segundo plano (System Tray), captura regiões da tela via atalho global (multi-monitor e DPI misto) e envia o recorte para uma IA multimodal (OpenAI / OpenRouter) usando o perfil ativo selecionado em uma roda radial, exibindo a resposta em um balão flutuante com streaming, Markdown, chat de acompanhamento isolado e histórico local com favoritos.

---

## 2. Mapa da Documentação (`docs/`)

Consulte sempre os documentos abaixo antes de planejar ou implementar qualquer alteração:

| Documento | Conteúdo | Quando consultar |
|---|---|---|
| `docs/PRD.md` | Requisitos funcionais, fluxos do usuário, regras de negócio e escopo v1 vs. futuro | Ao iniciar qualquer task ou validar comportamento esperado |
| `docs/architecture.md` | Stack, camadas (Clean/Hexagonal), pacotes, schema SQLite, Win32 (hotkeys/DPAPI/DPI), streaming | Antes de definir contratos, pacotes, queries ou integrações |
| `docs/design-system.md` | Identidade visual Dark Mode dev-first ("sem cara de IA"), paleta, tipografia e anatomia dos componentes | Antes de qualquer trabalho de UI/CSS/JavaFX |
| `docs/coding-standards.md` | Padrões de código Java 21, MVVM leve na UI, DI manual, threading JavaFX, erros e Conventional Commits | Antes de escrever ou refatorar qualquer código de produção |
| `docs/tdd-guidelines.md` | Regras de SDD, ciclo Red-Green-Refactor, regras anti-trapaça e matriz de tipos de teste | Em todas as tasks, antes de planejar e escrever testes |
| `docs/roadmap.md` | Ordem das 11 tasks SDD, dependências, escopo e critérios de conclusão | Para escolher a próxima task e conferir dependências |
| `docs/specs/NNN-<slug>/` | `spec.md` e `plan.md` individuais de cada task | Antes e durante a implementação da task correspondente |
| `docs/skills/test-review/SKILL.md` | Skill `test-review`: auditoria de qualidade, integridade, mocks e confiabilidade dos testes | Obrigatoriamente após criar/alterar testes (revisão rápida no Red e auditoria completa pós-Green) e quando solicitado a auditar a suíte |

---

## 3. Fluxo Obrigatório de Trabalho (SDD + TDD)

Siga esta ordem rigorosamente em toda task:

1. **Branch da Task, Alinhamento Arquitetural e Dúvidas (ANTES de criar `spec.md` e `plan.md`):**
   - Crie uma branch própria para a task a partir da `main` no formato `feat/task-NNN-<slug>` (se ainda não estiver nela), verificando antes que o repositório está limpo.
   - Leia os documentos relevantes em `docs/` e o estado atual do código/specs anteriores.
   - **Sem escrever código nem criar/editar qualquer documentação no projeto nesta etapa**, apresente primeiro na conversa uma proposta técnica para alinhamento contendo:
     - **Estrutura proposta** para a task (componentes, pacotes, contratos/interfaces principais e fluxo de dados).
     - **Comparação de opções** de design/abordagem quando houver alternativas relevantes.
     - **Prós e contras das ferramentas, bibliotecas, APIs ou técnicas escolhidas** (justificando a escolha frente às alternativas).
     - **Dúvidas, ambiguidades e pontas soltas** sobre requisitos, contratos, casos de borda ou comportamentos esperados (perguntas objetivas ao usuário, sem suposições silenciosas).
   - **Aguarde a resposta e o alinhamento do usuário antes de redigir `spec.md` e `plan.md`.**
2. **Especificação e Plano (`docs/specs/NNN-<slug>/`):**
   - Somente após o alinhamento da etapa 1, crie `spec.md` (escopo, contratos, estados, edge cases, critérios de aceite) e `plan.md` (passos TDD e tipo de teste por requisito).
   - Só inicie o código de produção após a especificação e o plano estarem claros/alinhados; uma vez aprovados, faça commit local (`docs(spec): adicionar spec e plan da task NNN ...`).
3. **Implementação em TDD Rigoroso (com `test-review` integrado):**
   - Siga **Red → Green → Refactor** para cada comportamento da `spec.md`, ativando obrigatoriamente `docs/skills/test-review/SKILL.md` em dois checkpoints (foco profundo nos testes recém-criados/alterados + checagem de fronteiras/contratos com os testes existentes):
     - **Checkpoint Red (revisão rápida):** logo após escrever os testes e confirmar a falha esperada, audite asserções, bordas, mocks e fronteiras, aplicando ajustes antes de escrever o código de produção.
     - **Checkpoint Pós-Green/Refactor (auditoria completa):** após o código passar e refatorar, audite os testes frente ao código de produção real e às dependências, aplique os ajustes encontrados e reexecute a suíte.
   - A cada sub-bloco coeso concluído (Green + Refactor + `test-review` verde), faça um **commit local atômico** seguindo `docs/coding-standards.md` (Conventional Commits com resumo/corpo em português; referenciar tasks como `task NNN`, nunca `#NNN`). **Nunca commite na fase Red nem código quebrado.**
   - Use o tipo de teste correto por camada conforme `docs/tdd-guidelines.md`:
     - Domínio, geometria, posicionamento, filtros e regras puras → **Unitário puro** (sem I/O, rede ou JavaFX).
     - Cliente HTTP OpenAI/OpenRouter e streaming SSE → **Integração HTTP local** (servidor mock local; nunca chamar a internet).
     - Repositórios SQLite e armazenamento/expiração de imagens → **Integração real** (SQLite `:memory:` / `@TempDir`).
     - DPAPI Windows → **Integração condicional** (`@EnabledOnOs(OS.WINDOWS)`).
4. **Regressão Completa (Definition of Done):**
   - Antes de declarar qualquer task concluída, execute a **suíte completa** (`.\gradlew.bat check`) garantindo que **todos os testes da task atual e de todas as tasks anteriores** passam sem falhas nem regressões.
5. **Manutenção da Documentação, Progresso e Entrega da Branch:**
   - Ao concluir a task (após `.\gradlew.bat check` verde), marque a task como concluída (`[x]`) na seção *Progresso das Tasks* de `docs/roadmap.md` e faça o commit final na branch (`docs(roadmap): marcar task NNN como concluída`).
   - Se uma decisão técnica ou requisito mudar durante a implementação, atualize primeiro a documentação correspondente em `docs/` e `docs/specs/`.
   - **Nunca execute `git push`** nem merge automático na `main` sem ordem explícita do usuário — apenas avise que a branch da task está pronta para revisão/merge/push.

---

## 4. Regras Inegociáveis

### Qualidade e Integridade dos Testes
- **Proibido** apagar, comentar ou desabilitar testes (`@Disabled`) para fazer o build passar.
- **Proibido** enfraquecer asserções ou hardcodar caminhos condicionais só para satisfazer testes.
- **Obrigatório** testar caminhos de erro e casos de borda (ex.: 401/429/500, streaming interrompido, cantos/bordas de tela, DPI misto, expiração exata de histórico, preservação de favoritos).
- **Auditoria de testes (`test-review`):** siga rigorosamente `docs/skills/test-review/SKILL.md` em modo duplo — **automaticamente** durante o TDD (revisão rápida na fase Red e auditoria completa pós-Green, com foco profundo nos testes novos/alterados + fronteiras com os existentes, aplicando ajustes e revalidando a suíte em seguida) e **em modo somente-leitura** quando o usuário solicitar uma auditoria avulsa (sem editar arquivos durante a auditoria e pedindo aprovação explícita antes de aplicar correções).

### Arquitetura, Código, Banco de Dados e Segurança
- **Separação de camadas:** `UI (JavaFX / MVVM leve) → Aplicação (application/) → Domínio/Portas (domain/) ← Infraestrutura (infrastructure/)`. Regras de negócio nunca devem depender diretamente de JavaFX ou JNA/Win32.
- **Padrões Java 21 & DI:** siga `docs/coding-standards.md` (injeção manual por construtor via `AppContext`, sem Singletons globais, `record` imutáveis, `sealed interface` para estados, `Clock` e `UiDispatcher` injetáveis, zero I/O na JavaFX Application Thread, código em inglês).
- **Chaves primárias no SQLite:** sempre **UUID v7 (RFC 9562)** armazenado em **`BLOB` de 16 bytes (big-endian)** com `CHECK(length(...) = 16)`.
- **Integridade SQLite:** habilitar `PRAGMA foreign_keys = ON;` e `PRAGMA journal_mode = WAL;` em toda conexão; `conversations.profile_id` usa `ON DELETE SET NULL`; queries sempre via `PreparedStatement`.
- **Segurança & Resiliência:** API Keys por provedor criptografadas via **Windows DPAPI** (`SecretStore`, nunca em texto puro ou logs); instância única do app (*single-instance lock*); Markdown sem HTML bruto e links restritos a `http://`/`https://`; validação de *path traversal* nas imagens do histórico; normalização de imagens muito grandes.
- **Escopo de modelo/provedor:** lista dinâmica de modelos para OpenAI e OpenRouter alimentando um seletor unificado pesquisável com suporte a ID customizado digitado no mesmo campo (modelo global memorizado por provedor).

### Git, Branches e Commits
- **1 branch por task:** toda task roda em `feat/task-NNN-<slug>` criada a partir da `main`.
- **Commits locais automáticos nos marcos verdes:** siga Conventional Commits com tipo/escopo em inglês e resumo/corpo em português conforme `docs/coding-standards.md` (`docs(spec)` ao aprovar spec/plan → commits atômicos `feat`/`test`/`refactor` após Green + Refactor + `test-review` → `docs(roadmap)` ao finalizar; usar `task NNN`, nunca `#NNN`). **Proibido** commitar na fase Red ou com testes falhando.
- **Nunca dar `git push` nem merge automático na `main`:** o push e o merge ficam sempre sob decisão explícita do usuário.

### UI, Estética e i18n
- **Sem "cara de IA":** siga rigorosamente `docs/design-system.md` (Dark Mode sóbrio, confortável, voltado a devs; sem gradientes neon, glows exagerados ou ícones de brilho `✨`).
- **i18n obrigatório:** toda string visível ao usuário deve estar em `messages_pt_BR.properties` e `messages_en.properties` (nunca hardcoded na UI).

---

## 5. Comandos Essenciais

*(Disponíveis a partir da conclusão da Task 001, que inicializa o Gradle Wrapper)*

```powershell
# Rodar uma classe de teste específica durante o ciclo Red-Green
.\gradlew.bat test --tests "io.github.instantask.NomeDoTeste"

# Rodar build + suíte completa de regressão (obrigatório ao finalizar qualquer task)
.\gradlew.bat check

# Executar a aplicação localmente
.\gradlew.bat run

# Gerar imagem/instalador Windows (Task 011)
.\gradlew.bat jpackage
```
