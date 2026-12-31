package io.github.instantask.infrastructure.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.port.AiProviderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

class I18nServiceTest {

    private static final String TEST_BUNDLE = "i18n-test/test_messages";

    @Test
    void resolvesKeysInActiveLocaleIncludingUtf8Characters() {
        I18nService ptService = new I18nService(TEST_BUNDLE, AppLocale.PT_BR);
        I18nService enService = new I18nService(TEST_BUNDLE, AppLocale.EN);

        assertThat(ptService.currentLocale()).isEqualTo(AppLocale.PT_BR);
        assertThat(ptService.get("greeting.simple")).isEqualTo("Olá");

        assertThat(enService.currentLocale()).isEqualTo(AppLocale.EN);
        assertThat(enService.get("greeting.simple")).isEqualTo("Hello");
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    void doesNotLeakHostDefaultLocaleWhenResolvingBundles() {
        Locale originalDefault = Locale.getDefault();
        try {
            Locale.setDefault(Locale.of("pt", "BR"));
            I18nService enService = new I18nService(TEST_BUNDLE, AppLocale.EN);
            assertThat(enService.get("greeting.simple")).isEqualTo("Hello");

            Locale.setDefault(Locale.US);
            I18nService ptService = new I18nService(TEST_BUNDLE, AppLocale.PT_BR);
            assertThat(ptService.get("greeting.simple")).isEqualTo("Olá");
        } finally {
            Locale.setDefault(originalDefault);
        }
    }

    @Test
    void formatsParameterizedMessages() {
        I18nService ptService = new I18nService(TEST_BUNDLE, AppLocale.PT_BR);
        I18nService enService = new I18nService(TEST_BUNDLE, AppLocale.EN);

        assertThat(ptService.get("greeting.user", "Ana", 3))
                .isEqualTo("Olá, Ana! Você tem 3 perfis.");
        assertThat(enService.get("greeting.user", "Ana", 3))
                .isEqualTo("Hello, Ana! You have 3 profiles.");

        // Locale-specific number formatting (1.500 vs 1,500) and escaped apostrophes
        assertThat(ptService.get("greeting.apostrophe", "Ana", 1_500))
                .isEqualTo("Não esqueça d'água para Ana (1.500 itens).");
        assertThat(enService.get("greeting.apostrophe", "Ana", 1_500))
                .isEqualTo("Don't forget Ana (1,500 items).");
    }

    @Test
    void fallsBackToEnglishBundleWhenKeyIsMissingInPtBr() {
        I18nService ptService = new I18nService(TEST_BUNDLE, AppLocale.PT_BR);

        assertThat(ptService.hasKey("only.in.english")).isTrue();
        assertThat(ptService.get("only.in.english")).isEqualTo("English fallback value");
    }

    @Test
    void returnsRawKeyWhenMissingInAllBundles() {
        I18nService service = new I18nService(TEST_BUNDLE, AppLocale.PT_BR);

        assertThat(service.hasKey("missing.unknown.key")).isFalse();
        assertThat(service.get("missing.unknown.key")).isEqualTo("missing.unknown.key");
        assertThat(service.get("missing.unknown.key", "arg")).isEqualTo("missing.unknown.key");
    }

    @Test
    void returnsRawPatternWhenMessageFormatIsMalformed() {
        I18nService service = new I18nService(TEST_BUNDLE, AppLocale.EN);

        assertThat(service.get("malformed.pattern", "value"))
                .isEqualTo("Broken {0 pattern");
    }

    @Test
    void rejectsNullOrBlankKeysAndNullLocales() {
        assertThatThrownBy(() -> new I18nService(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new I18nService("   ", AppLocale.EN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new I18nService("i18n-test/missing_bundle", AppLocale.EN))
                .isInstanceOf(IllegalStateException.class);

        I18nService service = new I18nService(TEST_BUNDLE, AppLocale.EN);

        assertThatThrownBy(() -> service.get(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.get(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.get("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.setLocale(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.addLocaleChangeListener(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.keysFor(null))
                .isInstanceOf(NullPointerException.class);

        assertThat(service.hasKey(null)).isFalse();
        assertThat(service.hasKey("   ")).isFalse();
    }

    @Test
    void notifiesListenersOnlyOnActualLocaleChangeAndSupportsUnsubscribe() throws Exception {
        I18nService service = new I18nService(TEST_BUNDLE, AppLocale.EN);
        List<AppLocale> observed = new ArrayList<>();

        AutoCloseable subscription = service.addLocaleChangeListener(observed::add);

        service.setLocale(AppLocale.EN);
        assertThat(observed).isEmpty();

        service.setLocale(AppLocale.PT_BR);
        assertThat(service.currentLocale()).isEqualTo(AppLocale.PT_BR);
        assertThat(service.get("greeting.simple")).isEqualTo("Olá");
        assertThat(observed).containsExactly(AppLocale.PT_BR);

        subscription.close();
        subscription.close(); // idempotent

        service.setLocale(AppLocale.EN);
        assertThat(service.currentLocale()).isEqualTo(AppLocale.EN);
        assertThat(observed).containsExactly(AppLocale.PT_BR);
    }

    @Test
    void productionBundlesHaveExactKeyParityAndNoBlankValues() {
        I18nService ptService = new I18nService(AppLocale.PT_BR);
        I18nService enService = new I18nService(AppLocale.EN);

        Set<String> ptKeys = ptService.keysFor(AppLocale.PT_BR);
        Set<String> enKeys = enService.keysFor(AppLocale.EN);

        assertThat(ptKeys).isNotEmpty();
        assertThat(enKeys).isNotEmpty();
        assertThat(ptKeys).containsExactlyInAnyOrderElementsOf(enKeys);

        for (String key : enKeys) {
            assertThat(ptService.get(key))
                    .as("PT-BR value for key '%s'", key)
                    .isNotBlank();
            assertThat(enService.get(key))
                    .as("EN value for key '%s'", key)
                    .isNotBlank();
        }

        for (AiProviderException.ErrorCode errorCode : AiProviderException.ErrorCode.values()) {
            String key = new AiProviderException(errorCode, 0, null).i18nKey();
            assertThat(ptKeys).as("PT-BR missing AI error key '%s'", key).contains(key);
            assertThat(enKeys).as("EN missing AI error key '%s'", key).contains(key);
        }
    }
}
