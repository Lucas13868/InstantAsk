package io.github.instantask.app;

import io.github.instantask.application.ProfileService;
import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.model.AppSettings;
import io.github.instantask.domain.model.ProfileDraft;
import io.github.instantask.domain.model.ProfileIcon;
import io.github.instantask.domain.port.ProfileRepository;
import io.github.instantask.domain.port.SecretStore;
import io.github.instantask.domain.port.SettingsRepository;
import io.github.instantask.domain.port.UiDispatcher;
import io.github.instantask.domain.service.UuidV7Generator;
import io.github.instantask.infrastructure.i18n.I18nService;
import io.github.instantask.infrastructure.persistence.AppPaths;
import io.github.instantask.infrastructure.persistence.SqliteDatabase;
import io.github.instantask.infrastructure.persistence.SqliteProfileRepository;
import io.github.instantask.infrastructure.persistence.SqliteSettingsRepository;
import io.github.instantask.infrastructure.win32.DpapiSecretStore;
import io.github.instantask.infrastructure.win32.WindowsDpapiDataProtector;
import io.github.instantask.ui.theme.FxUiDispatcher;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AppContext implements AutoCloseable {

    private final Clock clock;
    private final UiDispatcher uiDispatcher;
    private final I18nService i18n;
    private final SqliteDatabase database;
    private final UuidV7Generator uuidGenerator;
    private final SettingsRepository settingsRepository;
    private final ProfileRepository profileRepository;
    private final SecretStore secretStore;
    private final ProfileService profileService;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public AppContext(
            Clock clock,
            UiDispatcher uiDispatcher,
            I18nService i18n,
            SqliteDatabase database,
            UuidV7Generator uuidGenerator,
            SettingsRepository settingsRepository,
            ProfileRepository profileRepository,
            SecretStore secretStore,
            ProfileService profileService) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.uiDispatcher = Objects.requireNonNull(uiDispatcher, "uiDispatcher must not be null");
        this.i18n = Objects.requireNonNull(i18n, "i18n must not be null");
        this.database = Objects.requireNonNull(database, "database must not be null");
        this.uuidGenerator = Objects.requireNonNull(uuidGenerator, "uuidGenerator must not be null");
        this.settingsRepository = Objects.requireNonNull(settingsRepository, "settingsRepository must not be null");
        this.profileRepository = Objects.requireNonNull(profileRepository, "profileRepository must not be null");
        this.secretStore = Objects.requireNonNull(secretStore, "secretStore must not be null");
        this.profileService = Objects.requireNonNull(profileService, "profileService must not be null");
    }

    public static AppContext createDefault() {
        return createForDataDir(
                AppPaths.defaultDataDirectory(),
                Clock.systemUTC(),
                new FxUiDispatcher(),
                AppLocale.fromLocale(Locale.getDefault()));
    }

    public static AppContext createForDataDir(
            Path dataDirectory,
            Clock clock,
            UiDispatcher uiDispatcher,
            AppLocale fallbackLocale) {
        Objects.requireNonNull(dataDirectory, "dataDirectory must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        Objects.requireNonNull(uiDispatcher, "uiDispatcher must not be null");
        Objects.requireNonNull(fallbackLocale, "fallbackLocale must not be null");

        SqliteDatabase database = SqliteDatabase.openFile(AppPaths.databasePath(dataDirectory), clock);
        try {
            UuidV7Generator uuidGenerator = new UuidV7Generator(clock);
            SettingsRepository settingsRepository = new SqliteSettingsRepository(database);
            ProfileRepository profileRepository = new SqliteProfileRepository(database);
            SecretStore secretStore = new DpapiSecretStore(database, new WindowsDpapiDataProtector(), clock);
            ProfileService profileService = new ProfileService(
                    profileRepository, settingsRepository, uuidGenerator, clock);

            AppSettings initialSettings = settingsRepository.load(fallbackLocale);
            I18nService i18n = new I18nService(initialSettings.locale());

            profileService.seedDefaultsIfFirstRun(
                    initialSettings.locale(),
                    () -> defaultProfileDrafts(i18n));

            return new AppContext(
                    clock,
                    uiDispatcher,
                    i18n,
                    database,
                    uuidGenerator,
                    settingsRepository,
                    profileRepository,
                    secretStore,
                    profileService);
        } catch (RuntimeException e) {
            database.close();
            throw e;
        }
    }

    private static List<ProfileDraft> defaultProfileDrafts(I18nService i18n) {
        return List.of(
                new ProfileDraft(
                        i18n.get("profile.default.english_tutor.name"),
                        ProfileIcon.BOOK,
                        "#4B7BF5",
                        i18n.get("profile.default.english_tutor.personality"),
                        i18n.get("profile.default.english_tutor.instruction")),
                new ProfileDraft(
                        i18n.get("profile.default.explain_code.name"),
                        ProfileIcon.CODE,
                        "#3FB978",
                        i18n.get("profile.default.explain_code.personality"),
                        i18n.get("profile.default.explain_code.instruction")),
                new ProfileDraft(
                        i18n.get("profile.default.translator.name"),
                        ProfileIcon.LANGUAGES,
                        "#2AA198",
                        i18n.get("profile.default.translator.personality"),
                        i18n.get("profile.default.translator.instruction"))
        );
    }

    public Clock clock() {
        return clock;
    }

    public UiDispatcher uiDispatcher() {
        return uiDispatcher;
    }

    public I18nService i18n() {
        return i18n;
    }

    public UuidV7Generator uuidGenerator() {
        return uuidGenerator;
    }

    public SettingsRepository settingsRepository() {
        return settingsRepository;
    }

    public ProfileRepository profileRepository() {
        return profileRepository;
    }

    public SecretStore secretStore() {
        return secretStore;
    }

    public ProfileService profileService() {
        return profileService;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            database.close();
        }
    }
}
