package io.github.instantask.domain.port;

@FunctionalInterface
public interface UiDispatcher {
    void dispatch(Runnable action);
}
