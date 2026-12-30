package io.github.instantask.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.model.AppSettings;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.model.WheelMode;
import io.github.instantask.domain.service.UuidV7Generator;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteSettingsRepositoryTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void returnsDefaultsWhenSettingsTableIsEmpty() {
        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteSettingsRepository repo = new SqliteSettingsRepository(db);

            AppSettings loaded = repo.load(AppLocale.PT_BR);
            assertThat(loaded).isEqualTo(AppSettings.defaults(AppLocale.PT_BR));
        }
    }

    @Test
    void savesAndReloadsAllSettingsAcrossDatabaseReopen(@TempDir Path tempDir) {
        Path dbFile = tempDir.resolve("instantask.db");
        UUID activeProfileId = new UuidV7Generator(FIXED_CLOCK).next();

        AppSettings expected = new AppSettings(
                ProviderId.OPENROUTER,
                Map.of(
                        ProviderId.OPENAI, "gpt-4.1-mini",
                        ProviderId.OPENROUTER, "google/gemini-2.5-pro"),
                activeProfileId,
                AppLocale.PT_BR,
                "Ctrl+Alt+S",
                "Alt+W",
                WheelMode.PRESS_AND_CLICK,
                false,
                30,
                false,
                true);

        try (SqliteDatabase db = SqliteDatabase.openFile(dbFile, FIXED_CLOCK)) {
            SqliteSettingsRepository repo = new SqliteSettingsRepository(db);
            repo.save(expected);
        }

        try (SqliteDatabase reopened = SqliteDatabase.openFile(dbFile, FIXED_CLOCK)) {
            SqliteSettingsRepository repo = new SqliteSettingsRepository(reopened);
            AppSettings loaded = repo.load(AppLocale.EN);

            assertThat(loaded).isEqualTo(expected);
            assertThat(loaded.modelFor(ProviderId.OPENAI)).contains("gpt-4.1-mini");
            assertThat(loaded.modelFor(ProviderId.OPENROUTER)).contains("google/gemini-2.5-pro");
        }
    }

    @Test
    void clearingOneProviderModelAndActiveProfileDoesNotAffectOtherProviderModel() {
        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteSettingsRepository repo = new SqliteSettingsRepository(db);
            UUID profileId = new UuidV7Generator(FIXED_CLOCK).next();

            AppSettings initial = AppSettings.defaults(AppLocale.EN)
                    .withModel(ProviderId.OPENAI, "gpt-4o")
                    .withModel(ProviderId.OPENROUTER, "openai/gpt-4o")
                    .withActiveProfileId(profileId);
            repo.save(initial);

            AppSettings updated = initial
                    .withModel(ProviderId.OPENAI, null)
                    .withActiveProfileId(null);
            repo.save(updated);

            AppSettings reloaded = repo.load(AppLocale.EN);
            assertThat(reloaded.modelFor(ProviderId.OPENAI)).isEmpty();
            assertThat(reloaded.modelFor(ProviderId.OPENROUTER)).contains("openai/gpt-4o");
            assertThat(reloaded.activeProfileId()).isNull();
        }
    }

    @Test
    void supportsRawMetadataKeysAndFallsBackSafelyOnCorruptedValues() {
        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteSettingsRepository repo = new SqliteSettingsRepository(db);

            assertThat(repo.findRaw("seed.profiles.initialized")).isEmpty();
            repo.putRaw("seed.profiles.initialized", "true");
            assertThat(repo.findRaw("seed.profiles.initialized")).contains("true");

            // Inject corrupted values directly
            repo.putRaw("ai.active_provider", "broken-provider");
            repo.putRaw("wheel.mode", "invalid-mode");
            repo.putRaw("history.retention_days", "99999");
            repo.putRaw("profile.active_id", "not-a-uuid");

            AppSettings loaded = repo.load(AppLocale.PT_BR);
            assertThat(loaded.activeProvider()).isEqualTo(ProviderId.OPENAI);
            assertThat(loaded.wheelMode()).isEqualTo(WheelMode.HOLD_AND_RELEASE);
            assertThat(loaded.historyRetentionDays()).isEqualTo(AppSettings.DEFAULT_HISTORY_RETENTION_DAYS);
            assertThat(loaded.activeProfileId()).isNull();
        }
    }
}
