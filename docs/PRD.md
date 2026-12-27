# InstantAsk — Product Requirements Document (PRD)

## 1. Visão Geral

**InstantAsk** é um aplicativo desktop open-source para Windows que permite capturar qualquer região da tela via atalho global e enviar o recorte imediatamente para uma IA multimodal configurada com o perfil ativo do usuário. A resposta aparece em um balão flutuante próximo à área capturada, com suporte a streaming, Markdown, perguntas de acompanhamento com contexto isolado e histórico local com favoritos.

- **Público-alvo:** Uso pessoal, portfólio técnico e comunidade open-source (majoritariamente desenvolvedores e usuários avançados de Windows).
- **Licença / Distribuição:** Open-source no GitHub, distribuído como instalador autocontido para Windows (`.msi`/`.exe`), sem exigir instalação prévia de Java.
- **Idiomas:** Português (PT-BR) e Inglês (EN), configurável via i18n (`ResourceBundle`).

---

## 2. Fluxo Principal do Usuário

1. **Primeira execução:** Caso nenhuma API Key esteja configurada, a janela principal abre com um aviso objetivo orientando a escolher o provedor (OpenAI ou OpenRouter), inserir a chave e selecionar o modelo global. O app já vem com **3 perfis de exemplo** editáveis/removíveis (*Professor de Inglês*, *Explicar Código* e *Tradutor*).
2. **Segundo plano:** Ao fechar a janela principal, o aplicativo minimiza para a **System Tray** (bandeja do sistema) e continua aguardando as hotkeys globais.
3. **Troca rápida de perfil (Roda de Seleção):**
   - O usuário aciona a hotkey da roda (padrão `Alt + Q`).
   - Uma roda radial aparece centralizada na posição atual do cursor — ajustada automaticamente (*clamping*) para nunca sair dos limites da tela — exibindo até 8 perfis por página (com paginação via scroll do mouse se houver mais de 8), respeitando a ordem configurada pelo usuário.
   - **Modo padrão (Segurar e Soltar):** segura a hotkey, move o mouse na direção do perfil desejado e solta a hotkey para confirmar.
   - **Modo alternativo (Apertar e Clicar):** configurável nas opções; aperta a hotkey, clica no perfil (ou `Esc` para cancelar).
   - O perfil escolhido permanece ativo até ser trocado novamente.
4. **Captura de tela:**
   - O usuário aciona a hotkey de captura (padrão `Ctrl + Shift + A`).
   - Um overlay translúcido cobre todos os monitores (respeitando escalas/DPI individuais).
   - O usuário arrasta para selecionar a área retangular. `Esc` ou **botão direito do mouse** cancelam a captura.
   - Ao soltar o botão esquerdo do mouse, a captura é encerrada e enviada imediatamente à IA com o perfil ativo.
   - Caso exista um balão flutuante aberto na tela (mesmo fixado), o novo print **substitui** o balão atual.
5. **Balão flutuante de resposta:**
   - Abre próximo à área capturada (ajustado automaticamente para não sair dos limites do monitor/barra de tarefas) e pode ser arrastado pela tela.
   - Exibe a resposta em **streaming** com renderização de **Markdown** (títulos, listas, negrito/itálico, citações, código inline e blocos de código com botão copiar).
   - Permite **perguntas de acompanhamento** em caixa de texto simples (sem Markdown na caixa de entrada), mantendo contexto completo da imagem e dos turnos daquele balão. Cada novo print inicia uma conversa totalmente isolada.
   - **Fixado (Pin) por padrão:** não fecha ao clicar fora; nas configurações o usuário pode alternar para fechar ao perder o foco. Também possui botão de Pin no próprio balão.
   - Botões rápidos de **Copiar resposta**, **Favoritar** e **Fechar**.
6. **Histórico local:**
   - Salva automaticamente cada sessão (print comprimido + perfil usado + conversa completa).
   - Itens não favoritados expiram automaticamente após **14 dias** (prazo configurável).
   - Itens **favoritados** nunca são apagados automaticamente.
   - Na tela de Histórico, o usuário pode visualizar o print e a conversa, copiar textos, favoritar/desfavoritar e excluir manualmente (modo somente leitura; não reabre o chat).

---

## 3. Requisitos Funcionais

### RF01 — Perfis de Prompt
- Criar, editar, reordenar e excluir perfis (inclusive o último perfil existente).
- A ordem configurada pelo usuário define diretamente a sequência (e paginação) em que os perfis aparecem na roda de seleção rápida.
- **Regra de seleção ao excluir o perfil ativo:** ao excluir o perfil atualmente selecionado, o app seleciona automaticamente o perfil que assumiu a mesma posição/ordem; caso o perfil excluído fosse o último da lista, seleciona o perfil anterior; se não restar nenhum perfil, nenhum perfil fica selecionado.
- **Captura sem perfil ativo:** se o usuário tentar acionar a captura sem nenhum perfil selecionado (ou sem provedor/API Key/modelo configurados), o app exibe uma mensagem de erro clara orientando a configuração.
- Atributos de cada perfil:
  - **Nome** (obrigatório)
  - **Ícone** (conjunto curado de ícones monocromáticos)
  - **Cor de destaque** (paleta discreta para identificação rápida na roda)
  - **Personalidade** (*System Prompt*)
  - **Instrução / Resposta esperada** (*User Prompt* inicial enviado junto à imagem — **obrigatório**, retornando erro de validação caso não preenchido)
- Perfis iniciais pré-cadastrados na primeira execução (editáveis e removíveis).

### RF02 — Provedores de IA e Modelo Global
- Suporte inicial a **OpenAI** e **OpenRouter** (via arquitetura extensível `AiProvider`, preparada para futuros provedores e modelos locais como Ollama/LM Studio).
- API Key armazenada separadamente por provedor, criptografada localmente via **Windows DPAPI**.
- Seleção de **1 provedor ativo** e **1 modelo global memorizado por provedor** (ao alternar entre OpenAI e OpenRouter e voltar, o modelo escolhido em cada provedor é preservado; o modelo do provedor ativo aplica-se globalmente a todos os perfis).
- **Busca dinâmica de modelos por provedor:**
  - **OpenAI:** busca dinâmica via `GET /v1/models`, aplicando filtro inteligente para manter modelos de chat com visão (descartando modelos de áudio, embeddings, imagem-only, etc.).
  - **OpenRouter:** busca dinâmica via `GET /api/v1/models`, filtrando apenas modelos que aceitam entrada de imagem (`image`).
- **Seletor unificado de modelo (todos os provedores atuais e futuros):** campo único pesquisável que permite navegar pela lista de modelos carregados, filtrar em tempo real ao digitar e selecionar diretamente um ID customizado digitado pelo usuário (a própria lista exibe dinamicamente a opção de usar o nome digitado).
- Sem exposição de parâmetros avançados (temperatura, max_tokens, top_p).

### RF03 — Captura de Tela Multi-Monitor e DPI
- Captura retangular livre estilo Snipping Tool.
- Suporte completo a múltiplos monitores, coordenadas negativas e escalas DPI mistas (ex.: 100%, 125%, 150%, 200%).
- Envio imediato ao soltar o clique; cancelamento via `Esc` ou clique direito.
- Ignora seleções acidentais minúsculas (ex.: largura ou altura < 10px).

### RF04 — Roda de Seleção Rápida
- Atalho global configurável (padrão `Alt + Q`).
- Aparece na posição atual do cursor do mouse, ajustada automaticamente para não ultrapassar os limites do monitor (evitando cortes nas bordas/cantos da tela).
- Exibe os perfis na ordem exata definida pelo usuário (até 8 perfis por página; paginação por roda do mouse/scroll quando houver > 8 perfis, com indicador discreto de página).
- Zona morta central (*deadzone*): soltar o mouse no centro mantém o perfil atual sem trocar.
- Dois modos configuráveis: **Segurar e Soltar** (padrão) e **Apertar e Clicar**.

### RF05 — Balão Flutuante e Chat de Acompanhamento
- Posicionamento inteligente próximo ao retângulo capturado + movimentação livre por arraste.
- Streaming em tempo real (SSE) com estado de carregamento, opção de cancelar geração em andamento e tratamento claro de erros (chave inválida, sem internet, limite de taxa, modelo sem visão).
- Renderização Markdown nativa JavaFX nas respostas da IA; caixa de entrada de texto plano para perguntas de acompanhamento.
- Contexto preservado apenas dentro do mesmo balão; novo print substitui o balão anterior.
- Ações no balão: **Copiar**, **Favoritar**, **Fixar (Pin)**, **Fechar**.

### RF06 — Histórico Local e Retenção
- Armazenamento em SQLite (metadados e mensagens) + imagens JPEG comprimidas em disco (`%APPDATA%\InstantAsk\history\images\`).
- Retenção automática configurável (padrão: 14 dias), executada na inicialização e periodicamente em segundo plano.
- Exclusão sincronizada: ao expirar ou deletar um registro, o arquivo `.jpg` correspondente também é removido.
- Favoritos são imunes à expiração automática.
- Configurações extras: toggle **"Salvar imagem no histórico"** (ligado por padrão) e ação **"Limpar histórico não favoritado"**.

### RF07 — Segundo Plano e System Tray
- **Instância única:** abrir o aplicativo enquanto já existe uma instância em execução (inclusive na bandeja) traz a janela existente para frente em vez de abrir um segundo processo.
- Fechar a janela principal mantém o processo vivo na bandeja do sistema.
- Menu da bandeja: Abrir InstantAsk, Perfil ativo, Pausar/Retomar hotkeys, Iniciar com o Windows, Sair.
- Hotkeys globais configuráveis com validação de conflito e prevenção de atalhos inválidos.

---

## 4. Requisitos Não-Funcionais

- **Plataforma:** Windows 10 e Windows 11 (64-bit).
- **Runtime:** Java 21 (LTS) + JavaFX 21+, empacotado via `jlink` + `jpackage`.
- **Segurança e Privacidade:** Nenhum backend intermediário; chamadas diretas da máquina do usuário ao provedor escolhido. API Keys nunca persistidas em texto puro nem gravadas em logs.
- **Performance:** Abertura do overlay de captura e da roda radial em < 150ms; baixo uso de CPU em repouso na bandeja.
- **Qualidade de Engenharia:** Desenvolvimento guiado por especificações (SDD) e TDD rigoroso (ver [tdd-guidelines.md](./tdd-guidelines.md)).
- **Estética:** Interface escura, sóbria, confortável e voltada ao público desenvolvedor (ver [design-system.md](./design-system.md)).

---

## 5. Fora de Escopo na v1 (Futuro)

- Modelos locais (Ollama / LM Studio) — arquitetura já nascerá pronta via `AiProvider`.
- Outros provedores nativos (Anthropic direto, Google Gemini direto).
- Tema claro (Light Mode).
- Suporte a macOS / Linux.
- Reabrir conversas antigas do histórico para continuar interagindo.
- OCR local ou anotação/desenho sobre o print antes de enviar.
