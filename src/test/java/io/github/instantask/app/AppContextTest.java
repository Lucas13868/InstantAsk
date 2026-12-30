package io.github.instantask.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.model.AppSettings;
import io.github.instantask.domain.model.Profile;
import io.github.instantask.domain.port.UiDispatcher;
import io.github.instantask.ui.theme.FxUiDispatcher;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppContextTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void wiresPersistenceSeedsLocalizedProfilesAndPersistsAcrossReopen(@TempDir Path tempDir) {
        UiDispatcher directDispatcher = Runnable::run;

        try (AppContext firstRun = AppContext.createForDataDir(
                tempDir, FIXED_CLOCK, directDispatcher, AppLocale.PT_BR)) {
            assertThat(firstRun.clock()).isSameAs(FIXED_CLOCK);
            assertThat(firstRun.uiDispatcher()).isSameAs(directDispatcher);
            assertThat(firstRun.i18n().currentLocale()).isEqualTo(AppLocale.PT_BR);
            assertThat(firstRun.uuidGenerator()).isNotNull();
            assertThat(firstRun.settingsRepository()).isNotNull();
            assertThat(firstRun.profileRepository()).isNotNull();
            assertThat(firstRun.secretStore()).isNotNull();
            assertThat(firstRun.profileService()).isNotNull();

            List<Profile> seeded = firstRun.profileService().listProfiles();
            assertThat(seeded).extracting(Profile::name)
                    .containsExactly("Professor de Inglês", "Explicar Código", "Tradutor");
            assertThat(firstRun.profileService().getActiveProfile(AppLocale.PT_BR))
                    .contains(seeded.getFirst());

            // Persist locale change to EN
            AppSettings current = firstRun.settingsRepository().load(AppLocale.PT_BR);
            firstRun.settingsRepository().save(current.withLocale(AppLocale.EN));
        }

        // Second run must load persisted EN locale and NOT duplicate seeded profiles
        try (AppContext secondRun = AppContext.createForDataDir(
                tempDir, FIXED_CLOCK, directDispatcher, AppLocale.PT_BR)) {
            assertThat(secondRun.i18n().currentLocale()).isEqualTo(AppLocale.EN);
            assertThat(secondRun.profileService().listProfiles()).hasSize(3);
            assertThatCode(() -> {
                secondRun.close();
                secondRun.close();
            }).doesNotThrowAnyException();
        }
    }

    @Test
    void seedsEnglishDefaultProfilesWhenInitialLocaleIsEnglish(@TempDir Path tempDir) {
        try (AppContext context = AppContext.createForDataDir(
                tempDir, FIXED_CLOCK, Runnable::run, AppLocale.EN)) {
            assertThat(context.profileService().listProfiles())
                    .extracting(Profile::name)
                    .containsExactly("English Tutor", "Explain Code", "Translator");
        }
    }

    @Test
    void rejectsNullArgumentsInFactory() {
        Path tempPath = Path.of(".");
        UiDispatcher dispatcher = Runnable::run;

        assertThatThrownBy(() -> AppContext.createForDataDir(null, FIXED_CLOCK, dispatcher, AppLocale.EN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AppContext.createForDataDir(tempPath, null, dispatcher, AppLocale.EN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AppContext.createForDataDir(tempPath, FIXED_CLOCK, null, AppLocale.EN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AppContext.createForDataDir(tempPath, FIXED_CLOCK, dispatcher, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void fxUiDispatcherRejectsNullAction() {
        FxUiDispatcher dispatcher = new FxUiDispatcher();

        assertThatThrownBy(() -> dispatcher.dispatch(null))
                .isInstanceOf(NullPointerException.class);
    }
}
