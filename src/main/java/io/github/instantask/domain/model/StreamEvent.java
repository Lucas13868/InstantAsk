package io.github.instantask.domain.model;

import io.github.instantask.domain.port.AiProviderException;
import java.util.Objects;
import java.util.Optional;

public sealed interface StreamEvent
        permits StreamEvent.Delta, StreamEvent.Completed, StreamEvent.Cancelled, StreamEvent.Failed {

    record Delta(String text) implements StreamEvent {
        public Delta {
            Objects.requireNonNull(text, "Delta text must not be null");
            if (text.isEmpty()) {
                throw new IllegalArgumentException("Delta text must not be empty");
            }
        }
    }

    record Completed(String finishReason) implements StreamEvent {
        public Completed {
            finishReason = (finishReason == null || finishReason.isBlank()) ? null : finishReason.trim();
        }

        public Optional<String> finishReasonOptional() {
            return Optional.ofNullable(finishReason);
        }
    }

    record Cancelled() implements StreamEvent {
    }

    record Failed(AiProviderException error) implements StreamEvent {
        public Failed {
            Objects.requireNonNull(error, "error must not be null");
        }
    }
}
