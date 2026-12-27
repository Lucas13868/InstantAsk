# InstantAsk — Design System & Diretrizes Visuais

## 1. Filosofia Visual ("Dev-First, Sem Cara de IA")

O InstantAsk deve parecer uma **ferramenta de produtividade nativa e sóbria** (na mesma família visual de VS Code Dark Modern, Linear, Raycast e Obsidian) — nunca um produto genérico de IA.

### O que EVITAR explicitamente
- Gradientes neon roxo/rosa/ciano ou efeitos *glow* exagerados.
- Ícones de "brilhinho/estrelinha mágica" (`✨`) espalhados pela interface.
- Textos promocionais, badges chamativos ou animações lentas/teatrais.
- Poluição visual com dezenas de bordas grossas, sombras pesadas ou cores saturadas competindo entre si.

### O que PRIORIZAR
- **Calma e legibilidade:** alto contraste confortável (sem branco puro `#FFFFFF` agressivo sobre preto puro `#000000`).
- **Densidade equilibrada:** espaçamento limpo, hierarquia tipográfica clara, botões diretos com ícones monocromáticos finos (estilo Lucide/Feather).
- **Velocidade percebida:** transições curtas (80–140ms) ou instantâneas; foco em produtividade por teclado e mouse.
- **Familiaridade para devs:** badges de atalho estilo `<kbd>` (ex.: `Ctrl` + `Shift` + `A`), blocos de código monoespaçados com botão de copiar, texto selecionável.

---

## 2. Paleta de Cores (Dark Mode Padrão)

| Token | Hex | Uso |
|---|---|---|
| `--bg-canvas` | `#141417` | Fundo principal da janela de configurações |
| `--bg-surface` | `#1B1B1F` | Sidebar, cards, fundo do balão flutuante |
| `--bg-elevated` | `#232329` | Inputs, blocos de código, itens em hover, fatias da roda |
| `--border-subtle` | `#2C2C34` | Bordas de 1px entre painéis, divisores e contorno do balão |
| `--border-focus` | `#4B7BF5` | Foco de teclado / input ativo |
| `--text-primary` | `#E4E4E8` | Texto principal e respostas da IA |
| `--text-secondary` | `#9A9AA6` | Rótulos, timestamps, subtítulos, metadados |
| `--text-muted` | `#6B6B76` | Placeholders, dicas de atalho |
| `--accent` | `#4B7BF5` | Ação primária, seleção ativa, link |
| `--accent-hover` | `#5E8AF7` | Hover da ação primária |
| `--danger` | `#E05252` | Excluir, erro de requisição |
| `--warning` | `#D99B38` | Favorito (estrela ativa) e alertas |
| `--success` | `#3FB978` | Feedback discreto ("Copiado!", chave válida) |

### Paleta Curada de Cores para Perfis (Roda Radial)
Cores sóbrias e distinguíveis sem agressividade visual:
`#4B7BF5` (Azul), `#3FB978` (Verde), `#D99B38` (Âmbar), `#E06C75` (Coral), `#2AA198` (Teal), `#8E7CC3` (Lavanda sóbria), `#C678DD` (Ameixa suave), `#7F8C9B` (Ardósia).

---

## 3. Tipografia

- **UI & Prosa:** `Segoe UI Variable`, fallback `Segoe UI`, `sans-serif`.
  - Título de seção: `16px` SemiBold
  - Texto do corpo / resposta da IA: `13.5px` Regular, `line-height: 1.55`
  - Metadados / labels: `12px` Medium
- **Código & Atalhos:** `Cascadia Code`, fallback `JetBrains Mono`, `Consolas`, `monospace`.
  - Código inline e blocos de código: `12.5px`
  - Badges `<kbd>`: `11.5px` com fundo `#232329` e borda `#353540`.

---

## 4. Anatomia dos Componentes Principais

### 4.1 Balão Flutuante (Floating Bubble)
- **Dimensões:** Largura padrão `420px` (redimensionável horizontal/verticalmente dentro de limites seguros), altura adaptativa ao conteúdo até um máximo de ~65% da altura útil do monitor, ativando scroll interno suave depois disso.
- **Cabeçalho compacto (área arrastável):**
  - Esquerda: indicador colorido + nome do perfil ativo (ex.: `● Professor de Inglês`).
  - Direita: botões de ícone discretos com tooltip — **Copiar**, **Favoritar** (estrela), **Fixar/Pin** (ativo por padrão), **Fechar**.
- **Corpo (ScrollPane):**
  - Resposta da IA renderizada em Markdown JavaFX (texto selecionável).
  - Em caso de follow-up, mensagens do usuário aparecem alinhadas discretamente em card sutil `#232329` separando os turnos.
  - Durante streaming: indicador sutil pulsante no cabeçalho/rodapé + botão discreto "Parar".
- **Rodapé (Chat de acompanhamento):**
  - Campo de texto plano (`TextArea` de 1 linha expansível até 3 linhas, `Enter` envia, `Shift+Enter` quebra linha) com placeholder *"Perguntar algo sobre este print..."* + botão de enviar.
- **Borda e sombra:** Borda `1px solid #2C2C34`, cantos `10px`, sombra suave e discreta para separar do conteúdo atrás.

### 4.2 Roda de Seleção Rápida (Radial Wheel)
- **Forma:** Anel circular limpo (~280px de diâmetro) centralizado na posição atual do cursor (com ajuste automático nas bordas para nunca sair da tela), fundo escuro semitransparente (`rgba(20, 20, 23, 0.92)`), bordas finas `1px`.
- **Ordem das fatias:** Segue rigorosamente a ordem configurada pelo usuário na tela de Perfis (sentido horário a partir do topo; perfis 1–8 na página 1, 9–16 na página 2, etc.).
- **Centro (Deadzone ~48px):** Mostra o nome do perfil atualmente sob o cursor (ou "Cancelar / Manter atual" se o cursor permanecer no centro) e, se houver paginação (> 8 perfis), um indicador discreto `1 / 2` com ícone de scroll.
- **Fatias (até 8):** Cada fatia mostra o ícone monocromático do perfil + nome curto. A fatia sob o cursor ganha destaque limpo na borda externa usando a cor do perfil e fundo levemente elevado (`#282832`).
- **Feedback imediato:** Ao soltar/clicar, a roda fecha instantaneamente sem animações demoradas.

### 4.3 Overlay de Captura de Tela
- Escurecimento uniforme e sutil da tela (`rgba(0, 0, 0, 0.35)`).
- Área selecionada exibida em brilho real (100% nítida) com borda fina de `1.5px` em `#4B7BF5`.
- Pequena pill discreta perto do cursor/canto mostrando dimensões em pixels (`640 × 320`) e perfil ativo (`Professor de Inglês · Esc cancelar`).

### 4.4 Janela Principal (Configurações e Histórico)
Layout limpo de **2 colunas** (sidebar fixa à esquerda `200px` + área de conteúdo à direita):
1. **Perfis:** Lista de perfis à esquerda / cards limpos com botão "Novo perfil", controles para **reordenar** (refletindo diretamente a ordem da roda de seleção), excluir e editor lateral ou inline para Nome, Ícone, Cor, Personalidade e Instrução.
2. **IA & Modelos:** Seleção do provedor ativo (`OpenAI` / `OpenRouter`), campo mascarado de API Key por provedor (com botão testar conexão/olho) e **seletor unificado de modelo global** — combobox pesquisável que lista os modelos carregados da API, filtra em tempo real ao digitar e oferece dinamicamente a opção de selecionar o nome customizado digitado no próprio campo (funcionando de forma idêntica para qualquer provedor atual ou futuro).
3. **Atalhos & Comportamento:** Gravador de hotkeys (Captura e Roda), modo da roda (Segurar e Soltar / Apertar e Clicar), comportamento padrão do balão (Fixar por padrão / Fechar ao clicar fora), idioma (PT-BR / EN), Iniciar com Windows.
4. **Histórico:** Lista cronológica com filtro ("Todos" / "Favoritos") e busca por texto. Ao clicar em um item, exibe à direita a miniatura/preview ampliável do print + a conversa completa somente leitura, com ações de Copiar, Favoritar e Excluir. Rodapé discreto com configuração de retenção (dias), toggle "Salvar imagem no histórico" e botão "Limpar não favoritados".

---

## 5. Resiliência de Layout (Entradas Longas e Estados Assíncronos)

- **Truncamento seguro:** todo rótulo dinâmico (nomes de perfis na roda radial, cabeçalho do balão, lista lateral, IDs longos de modelos OpenRouter) deve aplicar `ellipsis` (`...`) com tooltip completo no hover — textos longos nunca podem estourar ou deformar o layout.
- **Conteúdo contido:** respostas da IA fazem quebra automática de linha (`wrap`) dentro da largura do balão; blocos de código extensos ou URLs longas usam scroll horizontal contido no próprio bloco.
- **Prevenção de duplo clique:** botões que disparam operações assíncronas (enviar follow-up, testar conexão, recarregar catálogo de modelos) ficam desabilitados com feedback sutil enquanto a operação está em andamento.
