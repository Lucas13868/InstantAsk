package io.github.instantask.domain.port;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.model.AppSettings;
import java.util.Optional;

public interface SettingsRepository {

    AppSettings load(AppLocale fallbackLocale);

    void save(AppSettings settings);

    Optional<String> findRaw(String key);

    void putRaw(String key, String value);
}
