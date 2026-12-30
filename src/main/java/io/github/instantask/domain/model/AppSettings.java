package io.github.instantask.domain.model;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record AppSettings(
        ProviderId activeProvider,
        Map<ProviderId, String> modelsByProvider,
        UUID activeProfileId,
        AppLocale locale,
        String captureHotkey,
        String wheelHotkey,
        WheelMode wheelMode,
        boolean pinBubbleByDefault,
        int historyRetentionDays,
        boolean saveHistoryImages,
        boolean startWithWindows
) {
    public static final String DEFAULT_CAPTURE_HOTKEY = "Ctrl+Shift+A";
    public static final String DEFAULT_WHEEL_HOTKEY = "Alt+Q";
    public static final int DEFAULT_HISTORY_RETENTION_DAYS = 14;
    public static final int MIN_HISTORY_RETENTION_DAYS = 1;
    public static final int MAX_HISTORY_RETENTION_DAYS = 365;

    public AppSettings {
        Objects.requireNonNull(activeProvider, "activeProvider must not be null");
        Objects.requireNonNull(modelsByProvider, "modelsByProvider must not be null");
        Objects.requireNonNull(locale, "locale must not be null");
        captureHotkey = validateHotkey(captureHotkey, "captureHotkey");
        wheelHotkey = validateHotkey(wheelHotkey, "wheelHotkey");
        Objects.requireNonNull(wheelMode, "wheelMode must not be null");
        if (historyRetentionDays < MIN_HISTORY_RETENTION_DAYS || historyRetentionDays > MAX_HISTORY_RETENTION_DAYS) {
            throw new IllegalArgumentException(
                    "historyRetentionDays must be between " + MIN_HISTORY_RETENTION_DAYS
                            + " and " + MAX_HISTORY_RETENTION_DAYS + ", got " + historyRetentionDays);
        }

        EnumMap<ProviderId, String> sanitizedModels = new EnumMap<>(ProviderId.class);
        for (Map.Entry<ProviderId, String> entry : modelsByProvider.entrySet()) {
            ProviderId key = Objects.requireNonNull(entry.getKey(), "modelsByProvider key must not be null");
            String value = entry.getValue();
            if (value != null && !value.isBlank()) {
                sanitizedModels.put(key, value.trim());
            }
        }
        modelsByProvider = Collections.unmodifiableMap(sanitizedModels);
    }

    public static AppSettings defaults(AppLocale initialLocale) {
        Objects.requireNonNull(initialLocale, "initialLocale must not be null");
        return new AppSettings(
                ProviderId.OPENAI,
                Map.of(),
                null,
                initialLocale,
                DEFAULT_CAPTURE_HOTKEY,
                DEFAULT_WHEEL_HOTKEY,
                WheelMode.HOLD_AND_RELEASE,
                true,
                DEFAULT_HISTORY_RETENTION_DAYS,
                true,
                false);
    }

    public Optional<String> modelFor(ProviderId providerId) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        return Optional.ofNullable(modelsByProvider.get(providerId));
    }

    public Optional<String> activeModel() {
        return modelFor(activeProvider);
    }

    public Optional<UUID> activeProfileIdOptional() {
        return Optional.ofNullable(activeProfileId);
    }

    public AppSettings withActiveProvider(ProviderId providerId) {
        return new AppSettings(
                providerId, modelsByProvider, activeProfileId, locale,
                captureHotkey, wheelHotkey, wheelMode, pinBubbleByDefault,
                historyRetentionDays, saveHistoryImages, startWithWindows);
    }

    public AppSettings withModel(ProviderId providerId, String modelId) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        EnumMap<ProviderId, String> updated = new EnumMap<>(ProviderId.class);
        updated.putAll(modelsByProvider);
        if (modelId == null || modelId.isBlank()) {
            updated.remove(providerId);
        } else {
            updated.put(providerId, modelId.trim());
        }
        return new AppSettings(
                activeProvider, updated, activeProfileId, locale,
                captureHotkey, wheelHotkey, wheelMode, pinBubbleByDefault,
                historyRetentionDays, saveHistoryImages, startWithWindows);
    }

    public AppSettings withActiveProfileId(UUID newActiveProfileId) {
        return new AppSettings(
                activeProvider, modelsByProvider, newActiveProfileId, locale,
                captureHotkey, wheelHotkey, wheelMode, pinBubbleByDefault,
                historyRetentionDays, saveHistoryImages, startWithWindows);
    }

    public AppSettings withLocale(AppLocale newLocale) {
        return new AppSettings(
                activeProvider, modelsByProvider, activeProfileId, newLocale,
                captureHotkey, wheelHotkey, wheelMode, pinBubbleByDefault,
                historyRetentionDays, saveHistoryImages, startWithWindows);
    }

    private static String validateHotkey(String hotkey, String fieldName) {
        if (hotkey == null || hotkey.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return hotkey.trim();
    }
}
