package io.github.instantask.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.port.UiDispatcher;
import io.github.instantask.infrastructure.i18n.I18nService;
import io.github.instantask.ui.theme.FxUiDispatcher;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AppContextTest {

    @Test
    void wiresInjectedDependenciesWithoutGlobalSingletons() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        UiDispatcher directDispatcher = Runnable::run;
        I18nService i18n = new I18nService(AppLocale.EN);

        try (AppContext context = new AppContext(fixedClock, directDispatcher, i18n)) {
            assertThat(context.clock()).isSameAs(fixedClock);
            assertThat(context.uiDispatcher()).isSameAs(directDispatcher);
            assertThat(context.i18n()).isSameAs(i18n);
        }
    }

    @Test
    void rejectsNullDependencies() {
        Clock clock = Clock.systemUTC();
        UiDispatcher dispatcher = Runnable::run;
        I18nService i18n = new I18nService(AppLocale.EN);

        assertThatThrownBy(() -> new AppContext(null, dispatcher, i18n))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AppContext(clock, null, i18n))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AppContext(clock, dispatcher, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void createsDefaultProductionContextAndClosesIdempotently() {
        AppContext context = AppContext.createDefault();

        assertThat(context.clock()).isNotNull();
        assertThat(context.uiDispatcher()).isInstanceOf(FxUiDispatcher.class);
        assertThat(context.i18n()).isNotNull();
        assertThat(context.i18n().get("app.name")).isEqualTo("InstantAsk");

        assertThatCode(() -> {
            context.close();
            context.close();
        }).doesNotThrowAnyException();
    }

    @Test
    void fxUiDispatcherRejectsNullAction() {
        FxUiDispatcher dispatcher = new FxUiDispatcher();

        assertThatThrownBy(() -> dispatcher.dispatch(null))
                .isInstanceOf(NullPointerException.class);
    }
}
