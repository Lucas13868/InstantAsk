package io.github.instantask.domain.port;

import java.util.concurrent.CompletableFuture;

public interface StreamHandle extends AutoCloseable {

    void cancel();

    boolean isDone();

    boolean isCancelled();

    CompletableFuture<Void> completionFuture();

    @Override
    default void close() {
        cancel();
    }
}
