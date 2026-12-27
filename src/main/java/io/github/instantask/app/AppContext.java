package io.github.instantask.app;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.port.UiDispatcher;
import io.github.instantask.infrastructure.i18n.I18nService;
import io.github.instantask.ui.theme.FxUiDispatcher;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AppContext implements AutoCloseable {

    private final Clock clock;
    private final UiDispatcher uiDispatcher;
    private final I18nService i18n;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public AppContext(Clock clock, UiDispatcher uiDispatcher, I18nService i18n) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.uiDispatcher = Objects.requireNonNull(uiDispatcher, "uiDispatcher must not be null");
        this.i18n = Objects.requireNonNull(i18n, "i18n must not be null");
    }

    public static AppContext createDefault() {
        Clock clock = Clock.systemUTC();
        UiDispatcher uiDispatcher = new FxUiDispatcher();
        I18nService i18n = new I18nService(AppLocale.fromLocale(Locale.getDefault()));
        return new AppContext(clock, uiDispatcher, i18n);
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

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            // Resources owned by AppContext (DB pools, hotkeys, schedulers) will be closed here in upcoming tasks.
        }
    }
}
