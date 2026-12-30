package io.github.instantask.infrastructure.persistence;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.model.AppSettings;
import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.model.WheelMode;
import io.github.instantask.domain.port.SettingsRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SqliteSettingsRepository implements SettingsRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(SqliteSettingsRepository.class);

    private static final String KEY_ACTIVE_PROVIDER = "ai.active_provider";
    private static final String KEY_MODEL_PREFIX = "ai.model.";
    private static final String KEY_ACTIVE_PROFILE_ID = "profile.active_id";
    private static final String KEY_LOCALE = "app.locale";
    private static final String KEY_CAPTURE_HOTKEY = "hotkey.capture";
    private static final String KEY_WHEEL_HOTKEY = "hotkey.wheel";
    private static final String KEY_WHEEL_MODE = "wheel.mode";
    private static final String KEY_PIN_BUBBLE = "bubble.pin_by_default";
    private static final String KEY_HISTORY_RETENTION_DAYS = "history.retention_days";
    private static final String KEY_SAVE_HISTORY_IMAGES = "history.save_images";
    private static final String KEY_START_WITH_WINDOWS = "app.start_with_windows";

    private static final String SQL_SELECT_ALL = "SELECT key, value FROM settings";
    private static final String SQL_SELECT_ONE = "SELECT value FROM settings WHERE key = ?";
    private static final String SQL_UPSERT =
            "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value";
    private static final String SQL_DELETE = "DELETE FROM settings WHERE key = ?";

    private final SqliteDatabase database;

    public SqliteSettingsRepository(SqliteDatabase database) {
        this.database = Objects.requireNonNull(database, "database must not be null");
    }

    @Override
    public AppSettings load(AppLocale fallbackLocale) {
        Objects.requireNonNull(fallbackLocale, "fallbackLocale must not be null");

        Map<String, String> values = database.execute(conn -> {
            Map<String, String> map = new HashMap<>();
            try (PreparedStatement ps = conn.prepareStatement(SQL_SELECT_ALL);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getString("key"), rs.getString("value"));
                }
            }
            return map;
        });

        AppSettings defaults = AppSettings.defaults(fallbackLocale);

        ProviderId activeProvider = parseProvider(values.get(KEY_ACTIVE_PROVIDER), defaults.activeProvider());
        EnumMap<ProviderId, String> modelsByProvider = new EnumMap<>(ProviderId.class);
        for (ProviderId provider : ProviderId.values()) {
            String model = values.get(modelKey(provider));
            if (model != null && !model.isBlank()) {
                modelsByProvider.put(provider, model.trim());
            }
        }
        UUID activeProfileId = parseUuid(values.get(KEY_ACTIVE_PROFILE_ID));
        AppLocale locale = values.containsKey(KEY_LOCALE)
                ? AppLocale.fromTag(values.get(KEY_LOCALE))
                : defaults.locale();
        String captureHotkey = parseNonBlank(values.get(KEY_CAPTURE_HOTKEY), defaults.captureHotkey());
        String wheelHotkey = parseNonBlank(values.get(KEY_WHEEL_HOTKEY), defaults.wheelHotkey());
        WheelMode wheelMode = parseWheelMode(values.get(KEY_WHEEL_MODE), defaults.wheelMode());
        boolean pinBubble = parseBoolean(values.get(KEY_PIN_BUBBLE), defaults.pinBubbleByDefault());
        int retentionDays = parseRetentionDays(
                values.get(KEY_HISTORY_RETENTION_DAYS), defaults.historyRetentionDays());
        boolean saveImages = parseBoolean(values.get(KEY_SAVE_HISTORY_IMAGES), defaults.saveHistoryImages());
        boolean startWithWindows = parseBoolean(values.get(KEY_START_WITH_WINDOWS), defaults.startWithWindows());

        return new AppSettings(
                activeProvider,
                modelsByProvider,
                activeProfileId,
                locale,
                captureHotkey,
                wheelHotkey,
                wheelMode,
                pinBubble,
                retentionDays,
                saveImages,
                startWithWindows);
    }

    @Override
    public void save(AppSettings settings) {
        Objects.requireNonNull(settings, "settings must not be null");

        database.inTransaction(conn -> {
            upsert(conn, KEY_ACTIVE_PROVIDER, settings.activeProvider().id());
            for (ProviderId provider : ProviderId.values()) {
                Optional<String> model = settings.modelFor(provider);
                if (model.isPresent()) {
                    upsert(conn, modelKey(provider), model.get());
                } else {
                    deleteKey(conn, modelKey(provider));
                }
            }
            if (settings.activeProfileId() != null) {
                upsert(conn, KEY_ACTIVE_PROFILE_ID, settings.activeProfileId().toString());
            } else {
                deleteKey(conn, KEY_ACTIVE_PROFILE_ID);
            }
            upsert(conn, KEY_LOCALE, settings.locale().tag());
            upsert(conn, KEY_CAPTURE_HOTKEY, settings.captureHotkey());
            upsert(conn, KEY_WHEEL_HOTKEY, settings.wheelHotkey());
            upsert(conn, KEY_WHEEL_MODE, settings.wheelMode().id());
            upsert(conn, KEY_PIN_BUBBLE, Boolean.toString(settings.pinBubbleByDefault()));
            upsert(conn, KEY_HISTORY_RETENTION_DAYS, Integer.toString(settings.historyRetentionDays()));
            upsert(conn, KEY_SAVE_HISTORY_IMAGES, Boolean.toString(settings.saveHistoryImages()));
            upsert(conn, KEY_START_WITH_WINDOWS, Boolean.toString(settings.startWithWindows()));
            return null;
        });
    }

    @Override
    public Optional<String> findRaw(String key) {
        validateKey(key);
        return database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_SELECT_ONE)) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.ofNullable(rs.getString("value"));
                    }
                    return Optional.empty();
                }
            }
        });
    }

    @Override
    public void putRaw(String key, String value) {
        validateKey(key);
        Objects.requireNonNull(value, "value must not be null");
        database.execute(conn -> {
            upsert(conn, key, value);
            return null;
        });
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Setting key must not be null or blank");
        }
    }

    private static String modelKey(ProviderId provider) {
        return KEY_MODEL_PREFIX + provider.id();
    }

    private static void upsert(Connection conn, String key, String value) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SQL_UPSERT)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    private static void deleteKey(Connection conn, String key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SQL_DELETE)) {
            ps.setString(1, key);
            ps.executeUpdate();
        }
    }

    private static ProviderId parseProvider(String raw, ProviderId fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return ProviderId.fromId(raw);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Invalid stored active provider '{}'; falling back to {}", raw, fallback);
            return fallback;
        }
    }

    private static WheelMode parseWheelMode(String raw, WheelMode fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return WheelMode.fromId(raw);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Invalid stored wheel mode '{}'; falling back to {}", raw, fallback);
            return fallback;
        }
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Invalid stored active profile UUID '{}'; clearing active profile", raw);
            return null;
        }
    }

    private static String parseNonBlank(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return raw.trim();
    }

    private static boolean parseBoolean(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        if ("true".equalsIgnoreCase(raw.trim())) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw.trim())) {
            return false;
        }
        LOGGER.warn("Invalid stored boolean '{}'; falling back to {}", raw, fallback);
        return fallback;
    }

    private static int parseRetentionDays(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed >= AppSettings.MIN_HISTORY_RETENTION_DAYS
                    && parsed <= AppSettings.MAX_HISTORY_RETENTION_DAYS) {
                return parsed;
            }
            LOGGER.warn("Stored retention days {} out of range; falling back to {}", parsed, fallback);
            return fallback;
        } catch (NumberFormatException e) {
            LOGGER.warn("Invalid stored retention days '{}'; falling back to {}", raw, fallback);
            return fallback;
        }
    }
}
