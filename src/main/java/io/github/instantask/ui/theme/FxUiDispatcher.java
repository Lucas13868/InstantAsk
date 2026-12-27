package io.github.instantask.ui.theme;

import io.github.instantask.domain.port.UiDispatcher;
import java.util.Objects;
import javafx.application.Platform;

public final class FxUiDispatcher implements UiDispatcher {

    @Override
    public void dispatch(Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
