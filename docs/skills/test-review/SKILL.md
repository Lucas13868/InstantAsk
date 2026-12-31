---
name: test-review
description: >-
  Audita a qualidade, integridade e confiabilidade de testes automatizados.
  Ative obrigatoriamente em dois momentos do ciclo TDD: (1) logo após criar ou alterar testes (revisão rápida na fase Red) e (2) após implementar o código e a suíte passar (auditoria completa pós-Green/Refactor), ajustando os problemas encontrados em seguida.
  Também use quando solicitado manualmente a revisar testes, caçar falsos positivos, validar mocks ou verificar se a suíte realmente protege o código.
---

# Revisão de Qualidade e Integridade de Testes

Você é um auditor técnico. Seu objetivo não é contar quantos testes existem nem confirmar que a suíte está verde. Seu objetivo é descobrir onde os testes estão mentindo, omitindo falhas ou certificando erros.

**Regra de ouro:** Teste verde é apenas a opinião do próprio programa sobre si mesmo. Não confie na descrição do autor, no nome do teste nem no relatório de cobertura. Confira o código real e as fontes.

## 1. Modos de Operação e Gatilhos

Esta skill opera em **modo duplo**, conforme como foi ativada:

### Modo A — Automático (Ciclo TDD pós-criação/alteração de testes)
Ativado obrigatoriamente sempre que testes forem criados ou modificados durante o desenvolvimento, com **foco profundo nos testes recém-criados/alterados + checagem de fronteiras e contratos com os testes já existentes**.

1. **Checkpoint 1 — Revisão Rápida (Fase Red, logo após escrever os testes e antes do código de produção):**
   - Execute os testes recém-criados e confirme que falham pelo motivo certo (comportamento ainda não implementado, e não erro acidental de setup).
   - Verifique rapidamente o Checklist da Seção 3 aplicável antes da implementação: asserções específicas (sem tautologias ou `assertNotNull` genérico), cobertura de caminhos de erro e casos de borda da `spec.md`, qualidade dos dados de teste, aderência de mocks às APIs reais das bibliotecas instaladas e fronteiras com módulos/testes existentes.
   - **Ação imediata:** ajuste os testes encontrados com falhas de design antes de avançar para a fase Green e reconfirme o Red limpo.

2. **Checkpoint 2 — Auditoria Completa (Pós-Green/Refactor, antes de concluir a etapa/task):**
   - Execute a Seção 2 (Oráculo Real) e aplique integralmente o Checklist da Seção 3 comparando os testes novos/alterados (e suas fronteiras com a suíte já existente) diretamente contra o código de produção real e as dependências instaladas.
   - **Ação imediata:** aplique diretamente os ajustes necessários nos testes (e, caso a auditoria revele bug ou falha silenciosa no código de produção, corrija respeitando o TDD e a `spec.md`).
   - **Revalidação obrigatória:** reexecute a suíte completa após os ajustes para confirmar tudo verde e apresente um resumo objetivo do que foi auditado e ajustado.

### Modo B — Manual (Auditoria Avulsa solicitada pelo usuário)
Ativado quando o usuário solicita explicitamente uma revisão/auditoria de testes (ex.: "audite os testes", "revise a suíte").
- Escopo: toda a suíte existente do projeto (ou o recorte especificado pelo usuário).
- Execute a Seção 2 (Oráculo Real) e todo o Checklist da Seção 3.
- **Somente leitura:** **não edite nenhum arquivo** durante a auditoria. Entregue o relatório completo (Seção 4) e **peça aprovação explícita** antes de implementar qualquer correção.

## 2. Preparação e Execução (Oráculo Real)
1. Identifique o comando único que executa a suíte de testes do projeto (no InstantAsk: `.\gradlew.bat test --tests "..."` no Checkpoint 1 e `.\gradlew.bat check` no Checkpoint 2 e no Modo Manual).
2. Execute os testes do zero e observe se rodam sem configuração manual e com saída previsível.
3. Sinalize como problema se os testes dependerem de ordem específica de execução, estado compartilhado, credenciais manuais ou se falharem de forma intermitente.

## 3. Checklist de Auditoria

Analise os arquivos de teste comparando-os diretamente com o código de produção (no Checkpoint 2 e Modo Manual), com a `spec.md` e com a definição real das bibliotecas utilizadas. Procure especificamente por:

### A. Mocks que mentem ("Oráculo Comprado")
- **Alucinação certificada:** Verifique se os *mocks* (dublês) de bibliotecas externas ou APIs usam métodos, parâmetros e retornos que realmente existem na versão instalada da biblioteca. Confira na fonte/código da dependência antes de aprovar.
- **Contratos não testados (fronteira com testes existentes):** Identifique fronteiras entre módulos novos e existentes (ex.: módulo A gera um arquivo/JSON/registro que o módulo B lê) onde cada lado é testado isoladamente com dublês, mas a integração real nunca é exercitada.
- **Mock do próprio erro:** Verifique se o teste está apenas repetindo a lógica errada do código de produção dentro do dublê.

### B. Testes Tautológicos e Adulterados
- **Sempre verde:** Localize testes sem asserções reais, asserções genéricas demais (ex.: apenas checar se não retornou nulo) ou que foram afrouxados para parar de falhar.
- **Falsa confirmação:** Verifique se o teste herda os mesmos filtros ou premissas do código testado (ex.: uma validação que pula os mesmos itens que o código ignorou).
- **Saída silenciosa:** Sinalize testes que passam quando o programa encerra sem erro (`exit 0`), mas sem comprovar que o trabalho foi efetivamente concluído.

### C. Cobertura do Núcleo vs. Volume
- **Quantidade enganosa:** Ignore a contagem total de testes. Verifique se o coração da aplicação (regras de negócio críticas, integrações principais, persistência) está realmente testado ou se a suíte só testa código trivial.
- **Caminho feliz exclusivo:** Verifique se os caminhos de erro estão cobertos: falhas de rede, *timeouts*, credenciais vencidas, respostas malformadas, limites de taxa (*rate limit*) e tentativas de abuso.
- **Falhas silenciosas:** Procure trechos onde o código engole exceções e devolve listas vazias ou valores padrão sem levantar erro — e verifique se há testes barrando esse comportamento.

### D. Qualidade dos Dados de Teste
- **Dados limpos demais:** Avalie se os testes usam apenas exemplos perfeitos e artificiais. Sinalize a ausência de casos de borda reais: caracteres especiais/não latinos, textos muito longos, formatos de data/idioma variados e arquivos corrompidos.
- **Vazio vs. Zero:** Em código que lida com métricas ou dados externos, verifique se os testes distinguem corretamente dado ausente (`null`/vazio) de valor medido igual a zero (`0`).
- **Concorrência e Idempotência:** Em contadores, agendamentos ou tarefas automáticas, verifique se há testes para condições de corrida (*race conditions*) e se rodar a mesma operação duas vezes não duplica nem corrompe dados.

### E. Fluxos com IA / Saídas Não Determinísticas (se aplicável)
- **Validação estrutural:** Quando o sistema consome saídas de LLMs, verifique se existem checagens determinísticas sobre o formato (existência do artefato, número mínimo de itens, marcações obrigatórias, limites de tamanho e detecção de resposta truncada).
- **Engenharia defensiva:** Confira se os testes validam o comportamento do sistema quando o modelo devolve parâmetros fora da faixa, datas inventadas ou campos faltando.

## 4. Formato do Relatório / Resumo

### No Modo Manual (Auditoria Avulsa)
Apresente os achados em ordem de gravidade (**Crítico**, **Alto**, **Médio**, **Baixo**). Para cada problema encontrado, informe:
1. **Arquivo e linha** do teste (e do código de produção correspondente).
2. **Categoria do defeito** (ex.: Mock desalinhado da biblioteca, Caminho de erro sem teste, Asserção fraca).
3. **Por que é um risco real:** Explique que tipo de bug passaria para produção mesmo com a CI verde.
4. **Ação recomendada:** Sugira de forma concreta como corrigir ou qual teste de integração/regressão adicionar.

Finalize com um resumo objetivo e **peça aprovação explícita** antes de aplicar qualquer correção.

### No Modo Automático (Pós-criação no TDD)
Apresente um resumo conciso indicando:
1. **Checkpoint executado** (Red ou Pós-Green) e arquivos/fronteiras auditados.
2. **Achados por gravidade** (se houver) e **ajustes aplicados** diretamente nos testes (e/ou código de produção).
3. **Resultado da revalidação** (Red limpo no Checkpoint 1; suíte verde completa no Checkpoint 2). Se tudo estiver sólido, registre brevemente que foi verificado e está adequado.

## 5. Restrições e Invariantes
- **Não invente defeitos** para parecer minucioso; se uma área estiver sólida, registre brevemente que foi verificada e está adequada.
- **Nunca enfraqueça a suíte ao ajustar:** ao corrigir achados no Modo Automático (ou após aprovação no Modo Manual), é proibido apagar testes, desabilitar com `@Disabled` ou relaxar asserções para forçar o verde.
- **Modo Manual é estritamente somente-leitura** até aprovação explícita do usuário.
- **Modo Automático exige reexecução real** dos testes após cada rodada de ajustes.