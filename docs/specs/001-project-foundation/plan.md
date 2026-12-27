# Plan 001 — Fundação do Projeto, Build Gradle, i18n e Tema Base

## 1. Estratégia de Implementação (SDD + TDD)

Seguiremos estritamente o ciclo **Red → Green → Refactor** para cada módulo lógico, começando pelo esqueleto de build Gradle 9 + Java 21 Toolchain + Wrapper para habilitar a execução dos testes via `.\gradlew.bat test` e `.\gradlew.bat check`.

---

## 2. Mapeamento de Requisitos → Tipo de Teste

| Requisito / Comportamento | Tipo de Teste | Classe de Teste |
|---|---|---|
| Resolução de `AppLocale` (`fromLocale`, `fromTag`, fallback para `EN`, variantes `pt*` → `PT_BR`) | Unitário puro | `io.github.instantask.domain.model.AppLocaleTest` |
| `I18nService`: resolução PT-BR e EN, independência de `Locale.getDefault()`, UTF-8, `MessageFormat` com argumentos, fallback para EN, chave ausente retornando a própria chave, validação de chave nula/branca, listeners de troca de idioma + `close()`, paridade 100% entre `messages_pt_BR.properties` e `messages_en.properties` | Unitário puro | `io.github.instantask.infrastructure.i18n.I18nServiceTest` |
| `ThemePalette` & `dark-theme.css`: validação de formato hex das constantes, 8 cores curadas distintas de perfil, existência do recurso `/css/dark-theme.css` no classpath e presença de todos os tokens obrigatórios do Design System | Unitário puro | `io.github.instantask.ui.theme.ThemePaletteTest` |
| `AppContext`: wiring manual de dependências, validação contra argumentos nulos e ciclo `close()` limpo | Unitário puro | `io.github.instantask.app.AppContextTest` |
| Build completo, empacotamento de recursos e smoke de startup JavaFX | Verificação Gradle (`.\gradlew.bat check` + validação de compilação/startup) | Suíte completa |

---

## 3. Passos Ordenados

### Passo 1 — Build Gradle 9 + Java 21 Toolchain + Wrapper + Logging
Criar arquivos base do projeto:
- `settings.gradle.kts`
- `build.gradle.kts` (Java 21 toolchain, JavaFX 21 com classificador OS, SLF4J + Logback, JUnit 5 + `junit-platform-launcher` + AssertJ + Mockito)
- `gradle.properties` (UTF-8 e configurações limpas de build)
- Gerar Gradle Wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`)
- `src/main/resources/logback.xml` e `src/test/resources/logback-test.xml`

### Passo 2 — `AppLocale` (TDD: Red → Green → Refactor)
1. **RED:** Criar `AppLocale` mínimo (stub) ou escrever `AppLocaleTest` cobrindo `fromLocale` (`pt_BR`, `pt_PT`, `pt`, `en_US`, `en`, `es_ES`, `null`) e `fromTag` (`pt-BR`, `pt_BR`, `PT`, `en`, `en-US`, `fr-FR`, `""`, `null`). Executar teste e confirmar falha.
2. **GREEN:** Implementar `AppLocale` completo em `src/main/java/io/github/instantask/domain/model/AppLocale.java`.
3. **REFACTOR:** Revisar clareza e rodar `AppLocaleTest`.

### Passo 3 — `I18nService` e Bundles PT-BR / EN (TDD: Red → Green → Refactor)
1. Criar bundles de produção `src/main/resources/i18n/messages_pt_BR.properties` e `src/main/resources/i18n/messages_en.properties`, além de bundles sintéticos em `src/test/resources/i18n-test/` para testar fallback de chave ausente em PT-BR e erro de `MessageFormat`.
2. **RED:** Criar `I18nServiceTest` cobrindo todos os cenários da spec (incluindo teste de isolamento de `Locale.getDefault()` e teste de paridade exata entre os bundles de produção). Confirmar falha com stub mínimo.
3. **GREEN:** Implementar `I18nService` em `src/main/java/io/github/instantask/infrastructure/i18n/I18nService.java`.
4. **REFACTOR:** Limpar carregamento de propriedades UTF-8 e tratamento de listeners; reexecutar testes.

### Passo 4 — `ThemePalette` e `dark-theme.css` (TDD: Red → Green → Refactor)
1. **RED:** Criar `ThemePaletteTest` validando paleta hex do Design System, 8 cores únicas para perfis e presença dos tokens CSS em `/css/dark-theme.css`. Confirmar falha inicial.
2. **GREEN:** Criar `ThemePalette.java` e `src/main/resources/css/dark-theme.css`.
3. **REFACTOR:** Conferir fidelidade visual com `docs/design-system.md` (sem gradientes neon ou elementos "cara de IA").

### Passo 5 — `UiDispatcher`, `FxUiDispatcher`, `AppContext` e Shell JavaFX Mínimo (TDD: Red → Green → Refactor)
1. **RED:** Criar `AppContextTest` validando injeção de `Clock`, `UiDispatcher`, `I18nService` e rejeição de `null`. Confirmar falha inicial.
2. **GREEN:** Implementar `UiDispatcher`, `FxUiDispatcher`, `AppContext`, `InstantAskApp` e `Launcher`.
3. **REFACTOR:** Verificar zero strings hardcoded na UI e fechamento limpo de recursos.

### Passo 6 — Regressão Completa e Atualização do Roadmap
1. Executar `.\gradlew.bat check` e garantir 100% dos testes verdes.
2. Validar smoke da inicialização do app JavaFX (`InstantAskApp`).
3. Marcar Task 001 como concluída (`[x]`) em `docs/roadmap.md`.

---

## 4. Arquivos Previstos

### Produção (`src/main/`)
- `settings.gradle.kts`
- `build.gradle.kts`
- `gradle.properties`
- `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`
- `src/main/java/io/github/instantask/app/Launcher.java`
- `src/main/java/io/github/instantask/app/InstantAskApp.java`
- `src/main/java/io/github/instantask/app/AppContext.java`
- `src/main/java/io/github/instantask/domain/model/AppLocale.java`
- `src/main/java/io/github/instantask/domain/port/UiDispatcher.java`
- `src/main/java/io/github/instantask/infrastructure/i18n/I18nService.java`
- `src/main/java/io/github/instantask/ui/theme/ThemePalette.java`
- `src/main/java/io/github/instantask/ui/theme/FxUiDispatcher.java`
- `src/main/resources/i18n/messages_pt_BR.properties`
- `src/main/resources/i18n/messages_en.properties`
- `src/main/resources/css/dark-theme.css`
- `src/main/resources/logback.xml`

### Testes (`src/test/`)
- `src/test/java/io/github/instantask/domain/model/AppLocaleTest.java`
- `src/test/java/io/github/instantask/infrastructure/i18n/I18nServiceTest.java`
- `src/test/java/io/github/instantask/ui/theme/ThemePaletteTest.java`
- `src/test/java/io/github/instantask/app/AppContextTest.java`
- `src/test/resources/logback-test.xml`
- `src/test/resources/i18n-test/test_messages_en.properties`
- `src/test/resources/i18n-test/test_messages_pt_BR.properties`
