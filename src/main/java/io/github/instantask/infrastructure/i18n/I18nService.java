package io.github.instantask.infrastructure.i18n;

import io.github.instantask.domain.model.AppLocale;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class I18nService {

    private static final Logger LOGGER = LoggerFactory.getLogger(I18nService.class);
    private static final String DEFAULT_RESOURCE_PREFIX = "i18n/messages";

    private final Map<AppLocale, Map<String, String>> bundles;
    private final List<Consumer<AppLocale>> listeners = new CopyOnWriteArrayList<>();
    private final Object localeLock = new Object();
    private volatile AppLocale currentLocale;

    public I18nService(AppLocale initialLocale) {
        this(DEFAULT_RESOURCE_PREFIX, initialLocale);
    }

    I18nService(String resourcePrefix, AppLocale initialLocale) {
        Objects.requireNonNull(resourcePrefix, "resourcePrefix must not be null");
        if (resourcePrefix.isBlank()) {
            throw new IllegalArgumentException("resourcePrefix must not be blank");
        }
        this.currentLocale = Objects.requireNonNull(initialLocale, "initialLocale must not be null");
        this.bundles = loadAllBundles(resourcePrefix);
    }

    public AppLocale currentLocale() {
        return currentLocale;
    }

    public void setLocale(AppLocale locale) {
        Objects.requireNonNull(locale, "locale must not be null");
        boolean changed;
        synchronized (localeLock) {
            changed = this.currentLocale != locale;
            if (changed) {
                this.currentLocale = locale;
            }
        }
        if (changed) {
            for (Consumer<AppLocale> listener : listeners) {
                listener.accept(locale);
            }
        }
    }

    public AutoCloseable addLocaleChangeListener(Consumer<AppLocale> listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public String get(String key) {
        validateKey(key);
        AppLocale active = currentLocale;
        String value = bundles.get(active).get(key);
        if (value != null) {
            return value;
        }
        if (active != AppLocale.EN) {
            String fallback = bundles.get(AppLocale.EN).get(key);
            if (fallback != null) {
                return fallback;
            }
        }
        LOGGER.warn("Missing i18n key '{}' for locale {}", key, active.tag());
        return key;
    }

    public String get(String key, Object... args) {
        String pattern = get(key);
        if (args == null || args.length == 0) {
            return pattern;
        }
        try {
            MessageFormat format = new MessageFormat(pattern, currentLocale.toJavaLocale());
            return format.format(args);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Invalid MessageFormat pattern for i18n key '{}' (locale {}): {}",
                    key, currentLocale.tag(), e.getMessage());
            return pattern;
        }
    }

    public boolean hasKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        AppLocale active = currentLocale;
        if (bundles.get(active).containsKey(key)) {
            return true;
        }
        return active != AppLocale.EN && bundles.get(AppLocale.EN).containsKey(key);
    }

    public Set<String> keysFor(AppLocale locale) {
        Objects.requireNonNull(locale, "locale must not be null");
        return bundles.get(locale).keySet();
    }

    private static void validateKey(String key) {
        Objects.requireNonNull(key, "key must not be null");
        if (key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
    }

    private static Map<AppLocale, Map<String, String>> loadAllBundles(String resourcePrefix) {
        Map<AppLocale, Map<String, String>> loaded = new EnumMap<>(AppLocale.class);
        for (AppLocale locale : AppLocale.values()) {
            loaded.put(locale, loadBundle(resourcePrefix, locale));
        }
        return loaded;
    }

    private static Map<String, String> loadBundle(String resourcePrefix, AppLocale locale) {
        String resourcePath = resourcePrefix + "_" + locale.bundleSuffix() + ".properties";
        ClassLoader classLoader = I18nService.class.getClassLoader();
        try (InputStream stream = classLoader.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Missing i18n bundle resource: " + resourcePath);
            }
            Properties properties = new Properties();
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            Map<String, String> entries = new LinkedHashMap<>();
            for (String propertyName : properties.stringPropertyNames()) {
                entries.put(propertyName, properties.getProperty(propertyName));
            }
            return Collections.unmodifiableMap(entries);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load i18n bundle resource: " + resourcePath, e);
        }
    }
}
