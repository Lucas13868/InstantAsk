# InstantAsk — Diretrizes de SDD & TDD

Este documento define as regras obrigatórias de engenharia para o desenvolvimento de todas as tasks do **InstantAsk**.

---

## 1. Metodologia SDD (Spec-Driven Development)

Nenhuma linha de código de produção é escrita antes da especificação da task estar definida e revisada.

Antes de criar `spec.md` e `plan.md` — **sem escrever código nem criar/editar qualquer arquivo de documentação no projeto nessa etapa** — o agente deve analisar criticamente a task proposta frente aos documentos em `docs/` e ao código existente e apresentar na conversa:
1. **Proposta de estrutura** da solução (componentes, contratos principais e organização nas camadas).
2. **Comparação de opções** de abordagem/design aplicáveis à task.
3. **Prós e contras das ferramentas, bibliotecas, APIs ou técnicas escolhidas**, justificando a recomendação.
4. **Dúvidas, ambiguidades e pontas soltas** em aberto, com perguntas objetivas para o usuário (sem suposições silenciosas).

Somente após o alinhamento e as respostas do usuário, o agente redige a especificação e o plano da task.

Cada task do [roadmap.md](./roadmap.md) possui sua própria pasta em `docs/specs/NNN-<slug>/` contendo:
1. **`spec.md`**:
   - Objetivo e escopo exato da task (o que entra e o que NÃO entra).
   - Contratos de interfaces, modelos de dados, estados e fluxos.
   - Casos de borda (edge cases) e comportamento esperado em erros.
   - Critérios de aceite verificáveis.
2. **`plan.md`**:
   - Lista ordenada de passos de implementação seguindo TDD.
   - Mapeamento explícito: **qual tipo de teste** valida cada requisito e caso de borda.
   - Arquivos a criar/modificar.

---

## 2. Regras Inegociáveis de TDD

### 2.1 Ciclo Red → Green → Refactor (com `test-review`)
1. **RED (+ Revisão Rápida `test-review`):** Escrever primeiro o teste que especifica o comportamento esperado a partir da `spec.md`. Executar o teste e **confirmar que ele falha pelo motivo certo** (não por erro de compilação acidental depois de criado o esqueleto da assinatura). Em seguida, aplicar o **Checkpoint 1** de `docs/skills/test-review/SKILL.md` (foco profundo nos testes recém-criados/alterados + fronteiras com testes existentes) e ajustar imediatamente qualquer fragilidade antes de implementar.
2. **GREEN:** Escrever o mínimo de código de produção limpo necessário para fazer o teste passar.
3. **REFACTOR (+ Auditoria Completa `test-review`):** Melhorar clareza, coesão e nomes mantendo **toda a suíte verde**. Em seguida, executar o **Checkpoint 2** de `docs/skills/test-review/SKILL.md` (auditoria completa dos testes novos/alterados e fronteiras com os existentes frente ao código de produção real e às bibliotecas instaladas), corrigindo diretamente os achados e revalidando a suíte.

### 2.2 Integridade dos Testes (Anti-Trapaça)
- **Proibido excluir ou desabilitar testes (`@Disabled`)** para fazer o build passar. Se um requisito mudar formalmente, a `spec.md` deve ser atualizada primeiro e o ajuste no teste deve ser explicitamente justificado.
- **Proibido relaxar asserções** (ex.: trocar validação de payload exato por `assertNotNull`, ou ignorar ordem/campos críticos só para o teste ficar verde).
- **Proibido hardcodar retornos ou lógica condicional específica de teste** no código de produção.
- **Testar comportamento observável, não detalhes internos frágeis:** evite over-mocking que testa se o método chamou o próprio mock em vez de validar o resultado real.
- **Casos de erro e borda são obrigatórios:** todo requisito com validação, I/O, rede, concorrência ou geometria deve ter testes tanto para o caminho feliz quanto para falhas/limites.

---

## 3. Pirâmide e Escolha do Tipo de Teste Correto

| O que está sendo testado | Tipo de teste obrigatório | Ferramentas / Regras |
|---|---|---|
| Lógica de domínio, geometria da roda radial, posicionamento do balão, gerenciamento de contexto da conversa, regras de retenção, validação de hotkeys | **Teste Unitário Puro** | JUnit 5 + AssertJ. Sem banco, sem disco, sem rede, sem JavaFX. Execução em milissegundos. |
| Parser SSE, cliente OpenAI / OpenRouter, catálogo dinâmico de modelos (OpenAI e OpenRouter) | **Teste de Integração HTTP Local** | Servidor HTTP mock local (ex.: OkHttp `MockWebServer` ou `WireMock`) servindo chunks SSE reais, erros HTTP 401/429/500 e JSONs de `/v1/models` e `/api/v1/models`. **Nunca** chamar a internet em testes automatizados. |
| Repositórios SQLite, migrations, limpeza de histórico + arquivos `.jpg` no disco | **Teste de Integração Real** | SQLite real (`jdbc:sqlite::memory:` ou `@TempDir`) + diretório temporário `@TempDir` verificando criação, compressão e exclusão física dos arquivos. |
| Windows DPAPI (`CryptProtectData`/`CryptUnprotectData`) | **Teste de Integração OS-conditional** | `@EnabledOnOs(OS.WINDOWS)` testando round-trip real de encriptação/decriptação + teste unitário com `SecretStore` fake nas camadas consumidoras. |
| Lógica de telas (`ViewModel`) e renderização Markdown (`flexmark` → nós JavaFX) | **Unitário de ViewModel + Teste leve de nós JavaFX** | 100% da lógica de estado, validação e filtros testada em `ViewModel` puro (JUnit 5, sem JavaFX); `MarkdownToFxRenderer` validado diretamente na árvore de nós gerada (sem dependência de `TestFX`). |
| Hotkeys Win32 / Captura de tela multi-monitor | **Unitário na matemática/estado + Teste de Integração/Fumaça manual assistido** | Toda conversão de coordenadas lógicas↔físicas, clamping DPI e máquina de estados do *hold-and-release* é testada unitariamente; as chamadas Win32 nativas têm testes de integração isolados e checklist de verificação manual no Windows. |

---

## 4. Critério de Conclusão de uma Task (Definition of Done)

Uma task só é considerada **concluída** quando:
1. Todos os requisitos e casos de borda descritos em `docs/specs/NNN-<slug>/spec.md` estão implementados.
2. Todos os testes unitários e de integração previstos no `plan.md` foram escritos seguindo Red-Green-Refactor, auditados via `test-review` (Checkpoints Red e Pós-Green com ajustes aplicados) e passam com `./gradlew check`.
3. Nenhum teste pré-existente de tasks anteriores foi quebrado, removido ou enfraquecido.
4. Nenhuma API Key ou dado sensível aparece em logs ou arquivos em texto puro.
5. Strings visíveis ao usuário estão externalizadas em `messages_pt_BR.properties` e `messages_en.properties`.
