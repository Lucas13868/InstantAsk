# Spec 001 — Fundação do Projeto, Build Gradle, i18n e Tema Base

## 1. Objetivo

Estabelecer a fundação técnica do **InstantAsk** com build Gradle Kotlin DSL (Java 21 LTS + JavaFX 21), estrutura de pacotes orientada à arquitetura em camadas, serviço de internacionalização (`I18nService`) com suporte a PT-BR e EN, tema base Dark Mode dev-first (`dark-theme.css` + `ThemePalette`), configuração base de logging (SLF4J + Logback), *Composition Root* inicial (`AppContext`), `UiDispatcher` e aplicação JavaFX mínima executável.

---

## 2. Escopo

### O que ENTRA nesta task
- Projeto Gradle 9 com Kotlin DSL (`settings.gradle.kts`, `build.gradle.kts`) e Gradle Wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`).
- Java Toolchain fixado em **Java 21 (LTS)** (independente da versão no `JAVA_HOME` do ambiente, ex.: JDK 25).
- Dependências JavaFX 21 (`javafx-base`, `javafx-graphics`, `javafx-controls`) com detecção automática do classificador de plataforma.
- Stack de testes configurada: JUnit 5 (`junit-jupiter` + `junit-platform-launcher`), AssertJ e Mockito.
- Stack de logging configurada: SLF4J + Logback (`logback.xml` com console + arquivo rotativo em `%APPDATA%\InstantAsk\logs\instantask.log`, e `logback-test.xml` apenas console para testes).
- Estrutura inicial de pacotes sob `io.github.instantask`:
  - `io.github.instantask.app` (`Launcher`, `InstantAskApp`, `AppContext`)
  - `io.github.instantask.domain.model` (`AppLocale`)
  - `io.github.instantask.domain.port` (`UiDispatcher`)
  - `io.github.instantask.infrastructure.i18n` (`I18nService`)
  - `io.github.instantask.ui.theme` (`ThemePalette`, `FxUiDispatcher`)
- Modelo `AppLocale` (`PT_BR`, `EN`) com resolução a partir de `java.util.Locale` e tags BCP-47.
- `I18nService` em Java puro (sem dependência de JavaFX) carregando `i18n/messages_pt_BR.properties` e `i18n/messages_en.properties` em UTF-8, com formatação parametrizada (`MessageFormat`), troca dinâmica de idioma com listeners canceláveis e fallback determinístico.
- `ThemePalette` + `src/main/resources/css/dark-theme.css` implementando integralmente a paleta de cores, tipografia e estilos base definidos em `docs/design-system.md`.
- Aplicação JavaFX mínima (`InstantAskApp` + `Launcher`) conectada ao `AppContext`, carregando `dark-theme.css` e strings via `I18nService`.

### O que NÃO ENTRA nesta task
- Banco SQLite, migrations, UUID v7, DPAPI ou repositórios (Task 002).
- Cliente HTTP OpenAI/OpenRouter ou streaming SSE (Task 003).
- Captura de tela multi-monitor (Task 004).
- Hotkeys globais Win32, single-instance lock, System Tray ou startup com Windows (Task 005).
- Renderizador Markdown ou sessão de conversa (Task 006).
- Balão flutuante, roda radial, histórico ou telas completas de configuração (Tasks 007–010).
- Empacotamento `jlink`/`jpackage`, instalador `.msi` ou CI (Task 011).

---

## 3. Contratos e Modelos

### 3.1 `AppLocale` (`io.github.instantask.domain.model.AppLocale`)
Enum representando os idiomas suportados pela aplicação:
- `PT_BR`: tag `"pt-BR"`, `Locale.of("pt", "BR")`, sufixo de bundle `"pt_BR"`.
- `EN`: tag `"en"`, `Locale.ENGLISH`, sufixo de bundle `"en"`.

Métodos públicos:
- `String tag()`
- `Locale toJavaLocale()`
- `String bundleSuffix()`
- `static AppLocale fromLocale(Locale locale)`:
  - Se `locale == null` → `EN`.
  - Se `locale.getLanguage()` for `"pt"` (case-insensitive, ex.: `pt`, `pt_BR`, `pt_PT`) → `PT_BR`.
  - Se `locale.getLanguage()` for `"en"` (case-insensitive, ex.: `en`, `en_US`, `en_GB`) → `EN`.
  - Qualquer outro idioma (ex.: `es_ES`, `fr_FR`, `de_DE`) → `EN`.
- `static AppLocale fromTag(String tag)`:
  - `null` ou em branco → `EN`.
  - Normaliza `trim()` e compara case-insensitive: `"pt"`, `"pt-br"`, `"pt_br"`, `"pt-pt"`, `"pt_pt"` → `PT_BR`; `"en"`, `"en-us"`, `"en_us"`, `"en-gb"`, `"en_gb"` → `EN`.
  - Qualquer outra tag desconhecida → `EN`.

### 3.2 `I18nService` (`io.github.instantask.infrastructure.i18n.I18nService`)
Serviço puro Java para resolução de mensagens internacionalizadas, sem uso de `Locale.getDefault()` implícito na resolução dos arquivos `.properties`.

Construtores:
- `public I18nService(AppLocale initialLocale)` — usa o prefixo padrão `"i18n/messages"`.
- `I18nService(String resourcePrefix, AppLocale initialLocale)` — construtor package-private para permitir testes unitários isolados com bundles sintéticos (ex.: chave faltando apenas em PT-BR).

Métodos públicos:
- `AppLocale currentLocale()`
- `void setLocale(AppLocale locale)`:
  - Rejeita `null` (`Objects.requireNonNull`).
  - Se o idioma mudar, atualiza o estado e notifica os listeners registrados com o novo `AppLocale`.
  - Se o idioma informado já for o atual, não notifica listeners redundantes.
- `AutoCloseable addLocaleChangeListener(Consumer<AppLocale> listener)`:
  - Rejeita `null`.
  - Retorna um handle cujo `close()` remove o listener (idempotente).
- `String get(String key)`:
  - Rejeita `null` (`NullPointerException`) e string em branco (`IllegalArgumentException`).
  - Busca primeiro no bundle do `currentLocale`.
  - Se não encontrada e `currentLocale != AppLocale.EN`, busca no bundle fallback `AppLocale.EN`.
  - Se ausente em ambos os bundles, registra `WARN` via SLF4J e retorna a própria `key` sem lançar exceção.
- `String get(String key, Object... args)`:
  - Resolve o padrão via `get(key)`.
  - Se `args == null` ou `args.length == 0`, retorna o texto diretamente.
  - Formata usando `new MessageFormat(pattern, currentLocale.toJavaLocale()).format(args)`.
  - Em caso de padrão inválido (`IllegalArgumentException`), registra `WARN` e retorna o padrão sem formatação.
- `boolean hasKey(String key)`:
  - Retorna `true` se a chave existir no bundle ativo ou no fallback `EN`; `false` para chave nula/vazia ou inexistente.
- `Set<String> keysFor(AppLocale locale)`:
  - Retorna conjunto imutável de todas as chaves definidas diretamente no arquivo `.properties` do idioma informado.

### 3.3 `UiDispatcher` (`io.github.instantask.domain.port.UiDispatcher`)
```java
@FunctionalInterface
public interface UiDispatcher {
    void dispatch(Runnable action);
}
```
- `FxUiDispatcher` (`io.github.instantask.ui.theme.FxUiDispatcher`): rejeita `null`; executa imediatamente se já estiver na JavaFX Application Thread (`Platform.isFxApplicationThread()`), caso contrário agenda via `Platform.runLater(action)`.

### 3.4 `ThemePalette` & `dark-theme.css`
- `ThemePalette` (`io.github.instantask.ui.theme.ThemePalette`) centraliza:
  - Caminho do recurso CSS: `"/css/dark-theme.css"`.
  - Constantes hex exatas da paleta do `docs/design-system.md` (`BG_CANVAS`, `BG_SURFACE`, `BG_ELEVATED`, `BORDER_SUBTLE`, `BORDER_FOCUS`, `TEXT_PRIMARY`, `TEXT_SECONDARY`, `TEXT_MUTED`, `ACCENT`, `ACCENT_HOVER`, `DANGER`, `WARNING`, `SUCCESS`).
  - Lista imutável `PROFILE_COLORS` com as 8 cores sóbrias da roda radial.
- `src/main/resources/css/dark-theme.css`:
  - Define todas as variáveis de cor (`-bg-canvas`, `-bg-surface`, `-bg-elevated`, `-border-subtle`, `-border-focus`, `-text-primary`, `-text-secondary`, `-text-muted`, `-accent`, `-accent-hover`, `-danger`, `-warning`, `-success`) no seletor `.root`.
  - Define tipografia padrão (`"Segoe UI Variable", "Segoe UI", sans-serif` e `"Cascadia Code", "JetBrains Mono", "Consolas", monospace`).
  - Define estilos sóbrios (sem gradientes neon nem glows) para botões, cards, inputs, labels, badges `<kbd>`, separadores, scrollbars e tooltips.

### 3.5 `AppContext` e Shell JavaFX Mínimo
- `AppContext` (`io.github.instantask.app.AppContext`) implementa `AutoCloseable`:
  - Recebe `Clock`, `UiDispatcher` e `I18nService` via construtor (DI manual, sem Singletons estáticos).
  - Fornece `static AppContext createDefault()` usando `Clock.systemUTC()`, `FxUiDispatcher` e `I18nService(AppLocale.fromLocale(Locale.getDefault()))`.
- `InstantAskApp` (`io.github.instantask.app.InstantAskApp`):
  - Inicializa `AppContext.createDefault()`.
  - Monta uma `Scene` minimalista Dark Mode aplicando `ThemePalette.STYLESHEET_PATH` e textos vindos 100% do `I18nService` (incluindo seletor simples PT-BR / EN para validar visualmente a troca de idioma e o tema).
  - Encerra `AppContext` em `stop()`.
- `Launcher` (`io.github.instantask.app.Launcher`):
  - Ponto de entrada `main(String[] args)` que delega para `InstantAskApp.launchApp(args)` (compatível com execução via classpath e Gradle `run`).

---

## 4. Casos de Borda e Tratamento de Erros

1. **SO com idioma não suportado** (ex.: `es_ES`, `ja_JP`) ou `Locale` nulo → `AppLocale.fromLocale(...)` resolve deterministically para `EN`.
2. **Variantes regionais de português** (`pt`, `pt_PT`, `pt_BR`) → resolvem para `PT_BR`.
3. **Independência do `Locale.getDefault()` do host:** solicitar `EN` em uma máquina com Windows em PT-BR deve retornar rigorosamente as strings de `messages_en.properties`, nunca vazar strings de `messages_pt_BR.properties`.
4. **Chave presente apenas no bundle `EN` com locale ativo `PT_BR`:** `I18nService.get(key)` faz fallback automático para o valor de `EN`.
5. **Chave ausente em todos os bundles:** retorna a própria `key` sem lançar exceção e registra log `WARN`.
6. **Chave nula ou em branco em `get(...)`:** `null` lança `NullPointerException`; vazia/espaços lança `IllegalArgumentException`.
7. **Formatação com argumentos (`MessageFormat`):** suporta acentos/UTF-8 e apóstrofos; se um padrão de mensagem for sintaticamente inválido, não quebra a aplicação e retorna o padrão bruto com log `WARN`.
8. **Paridade entre bundles de produção:** teste automatizado garante que `messages_pt_BR.properties` e `messages_en.properties` possuem exatamente o mesmo conjunto de chaves e nenhum valor em branco.
9. **Listeners de troca de idioma:** chamar `setLocale` com o mesmo idioma não dispara notificações; fechar o `AutoCloseable` impede notificações futuras.
10. **Logs em testes:** `logback-test.xml` evita criar arquivos ou diretórios no `%APPDATA%` durante a execução da suíte de testes.

---

## 5. Critérios de Aceite

- [x] Projeto compila com **Java 21 LTS** via Gradle Wrapper (`.\gradlew.bat check`), mesmo quando `JAVA_HOME` aponta para JDK 25.
- [x] Todos os testes unitários de `AppLocale`, `I18nService` (incluindo fallback, parâmetros, UTF-8, listeners e paridade entre bundles PT-BR/EN), `ThemePalette` (tokens + existência e integridade do CSS) e `AppContext` passam sem falhas.
- [x] Zero strings hardcoded visíveis na UI da janela mínima.
- [x] `dark-theme.css` reflete fielmente a paleta e filosofia dev-first de `docs/design-system.md`.
- [x] Aplicação JavaFX mínima sobe sem erros com `.\gradlew.bat run` (validação smoke).
- [x] `.\gradlew.bat check` conclui com sucesso e zero warnings críticos.
