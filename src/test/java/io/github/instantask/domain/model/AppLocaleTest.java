package io.github.instantask.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AppLocaleTest {

    @Test
    void exposesExpectedMetadataForEachLocale() {
        assertThat(AppLocale.PT_BR.tag()).isEqualTo("pt-BR");
        assertThat(AppLocale.PT_BR.bundleSuffix()).isEqualTo("pt_BR");
        assertThat(AppLocale.PT_BR.toJavaLocale()).isEqualTo(Locale.of("pt", "BR"));

        assertThat(AppLocale.EN.tag()).isEqualTo("en");
        assertThat(AppLocale.EN.bundleSuffix()).isEqualTo("en");
        assertThat(AppLocale.EN.toJavaLocale()).isEqualTo(Locale.ENGLISH);
    }

    @Test
    void mapsPortugueseLocalesToPtBr() {
        assertThat(AppLocale.fromLocale(Locale.of("pt", "BR"))).isEqualTo(AppLocale.PT_BR);
        assertThat(AppLocale.fromLocale(Locale.of("pt", "PT"))).isEqualTo(AppLocale.PT_BR);
        assertThat(AppLocale.fromLocale(Locale.of("pt"))).isEqualTo(AppLocale.PT_BR);
    }

    @Test
    void mapsEnglishAndUnsupportedOrNullLocalesToEn() {
        assertThat(AppLocale.fromLocale(Locale.ENGLISH)).isEqualTo(AppLocale.EN);
        assertThat(AppLocale.fromLocale(Locale.US)).isEqualTo(AppLocale.EN);
        assertThat(AppLocale.fromLocale(Locale.UK)).isEqualTo(AppLocale.EN);
        assertThat(AppLocale.fromLocale(Locale.of("es", "ES"))).isEqualTo(AppLocale.EN);
        assertThat(AppLocale.fromLocale(Locale.JAPAN)).isEqualTo(AppLocale.EN);
        assertThat(AppLocale.fromLocale(null)).isEqualTo(AppLocale.EN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pt", "pt-BR", "pt_BR", "PT-br", " pt_pt ", "pt-PT"})
    void mapsPortugueseTagsToPtBr(String tag) {
        assertThat(AppLocale.fromTag(tag)).isEqualTo(AppLocale.PT_BR);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "en", "en-US", "en_GB", "EN", "es-ES", "fr", "invalid-tag"})
    void mapsEnglishUnknownAndBlankTagsToEn(String tag) {
        assertThat(AppLocale.fromTag(tag)).isEqualTo(AppLocale.EN);
    }
}
