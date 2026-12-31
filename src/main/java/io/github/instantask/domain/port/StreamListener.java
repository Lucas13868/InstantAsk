package io.github.instantask.domain.port;

import io.github.instantask.domain.model.StreamEvent;

@FunctionalInterface
public interface StreamListener {

    void onEvent(StreamEvent event);
}
