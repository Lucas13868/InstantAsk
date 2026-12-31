package io.github.instantask.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.instantask.domain.model.StreamEvent;
import io.github.instantask.domain.port.AiProviderException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SseStreamParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SseStreamParser parser = new SseStreamParser(objectMapper, new HttpErrorClassifier(objectMapper));

    @Test
    void parsesStandardSseStreamIgnoringEmptyDeltasAndPreservingWhitespace() {
        String sse = """
                data: {"choices":[{"delta":{"role":"assistant"},"finish_reason":null}]}

                data: {"choices":[{"delta":{"content":""},"finish_reason":null}]}

                data: {"choices":[{"delta":{"content":"Olá"},"finish_reason":null}]}

                data: {"choices":[{"delta":{"content":" "},"finish_reason":null}]}

                data: {"choices":[{"delta":{"content":"mundo!\\n"},"finish_reason":null}]}

                data: {"choices":[{"delta":{},"finish_reason":"stop"}]}

                data: [DONE]

                """;

        List<StreamEvent> events = new ArrayList<>();
        parser.parse(
                new ByteArrayInputStream(sse.getBytes(StandardCharsets.UTF_8)),
                events::add,
                () -> false,
                () -> {},
                null);

        assertThat(events).containsExactly(
                new StreamEvent.Delta("Olá"),
                new StreamEvent.Delta(" "),
                new StreamEvent.Delta("mundo!\n"),
                new StreamEvent.Completed("stop"));
    }

    @Test
    void reconstructsMultibyteUtf8AcrossSingleByteChunksAndHandlesKeepAliveComments() {
        String sse = ": OPENROUTER PROCESSING\r\n"
                + "\r\n"
                + "data:{\"choices\":[{\"delta\":{\"content\":\"Ação: café 🚀\"},\"finish_reason\":null}]}\r\n"
                + "\r\n"
                + ": keep-alive\r\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\" — revisão\"},\"finish_reason\":\"stop\"}]}\r\n"
                + "\r\n"
                + "data: [DONE]\r\n\r\n";

        byte[] raw = sse.getBytes(StandardCharsets.UTF_8);
        InputStream oneByteAtATime = new InputStream() {
            private int index = 0;

            @Override
            public int read() {
                return index < raw.length ? (raw[index++] & 0xFF) : -1;
            }

            @Override
            public int read(byte[] b, int off, int len) {
                if (index >= raw.length) {
                    return -1;
                }
                b[off] = raw[index++];
                return 1;
            }
        };

        List<StreamEvent> events = new ArrayList<>();
        AtomicInteger activityCount = new AtomicInteger();

        parser.parse(oneByteAtATime, events::add, () -> false, activityCount::incrementAndGet, null);

        assertThat(events).containsExactly(
                new StreamEvent.Delta("Ação: café 🚀"),
                new StreamEvent.Delta(" — revisão"),
                new StreamEvent.Completed("stop"));
        assertThat(activityCount.get()).isGreaterThanOrEqualTo(5);
    }

    @Test
    void joinsMultiLineDataFieldsWithinSingleSseEvent() {
        String multiLineEvent = "data: {\"choices\":[{\"delta\":\n"
                + "data: {\"content\":\"Multi-line JSON\"},\"finish_reason\":\"stop\"}]}\n"
                + "\n"
                + "data: [DONE]\n\n";

        List<StreamEvent> events = new ArrayList<>();
        parser.parse(
                new ByteArrayInputStream(multiLineEvent.getBytes(StandardCharsets.UTF_8)),
                events::add,
                () -> false,
                () -> {},
                null);

        assertThat(events).containsExactly(
                new StreamEvent.Delta("Multi-line JSON"),
                new StreamEvent.Completed("stop"));
    }

    @Test
    void handlesMidStreamErrorEventAndSanitizesSecrets() {
        String sse = """
                data: {"choices":[{"delta":{"content":"Parcial"},"finish_reason":null}]}

                data: {"error":{"message":"Rate limit hit for sk-secret-1234567890","code":429}}

                """;

        List<StreamEvent> events = new ArrayList<>();
        parser.parse(
                new ByteArrayInputStream(sse.getBytes(StandardCharsets.UTF_8)),
                events::add,
                () -> false,
                () -> {},
                "sk-secret-1234567890");

        assertThat(events).hasSize(2);
        assertThat(events.get(0)).isEqualTo(new StreamEvent.Delta("Parcial"));
        assertThat(events.get(1)).isInstanceOf(StreamEvent.Failed.class);
        AiProviderException error = ((StreamEvent.Failed) events.get(1)).error();
        assertThat(error.errorCode()).isEqualTo(AiProviderException.ErrorCode.RATE_LIMITED);
        assertThat(error.providerMessage().orElse("")).doesNotContain("sk-secret-1234567890");
    }

    @Test
    void completesCleanlyOnEofIfFinishReasonWasReceivedButFailsOnPrematureEof() {
        String eofWithFinish = "data: {\"choices\":[{\"delta\":{\"content\":\"Done\"},\"finish_reason\":\"stop\"}]}\n\n";
        List<StreamEvent> completedEvents = new ArrayList<>();
        parser.parse(
                new ByteArrayInputStream(eofWithFinish.getBytes(StandardCharsets.UTF_8)),
                completedEvents::add,
                () -> false,
                () -> {},
                null);
        assertThat(completedEvents).containsExactly(
                new StreamEvent.Delta("Done"),
                new StreamEvent.Completed("stop"));

        String truncatedSse = "data: {\"choices\":[{\"delta\":{\"content\":\"Cut off\"},\"finish_reason\":null}]}\n\n";
        List<StreamEvent> failedEvents = new ArrayList<>();
        parser.parse(
                new ByteArrayInputStream(truncatedSse.getBytes(StandardCharsets.UTF_8)),
                failedEvents::add,
                () -> false,
                () -> {},
                null);
        assertThat(failedEvents).hasSize(2);
        assertThat(failedEvents.get(0)).isEqualTo(new StreamEvent.Delta("Cut off"));
        assertThat(((StreamEvent.Failed) failedEvents.get(1)).error().errorCode())
                .isEqualTo(AiProviderException.ErrorCode.NETWORK_ERROR);
    }

    @Test
    void failsWithInvalidResponseOnMalformedJsonEvent() {
        String malformed = "data: {\"choices\":[{\"delta\":\n\n";
        List<StreamEvent> events = new ArrayList<>();

        parser.parse(
                new ByteArrayInputStream(malformed.getBytes(StandardCharsets.UTF_8)),
                events::add,
                () -> false,
                () -> {},
                null);

        assertThat(events).hasSize(1);
        assertThat(((StreamEvent.Failed) events.getFirst()).error().errorCode())
                .isEqualTo(AiProviderException.ErrorCode.INVALID_RESPONSE);
    }

    @Test
    void stopsImmediatelyWhenCancelledMidStreamWithoutEmittingFailed() {
        String sse = """
                data: {"choices":[{"delta":{"content":"First"},"finish_reason":null}]}

                data: {"choices":[{"delta":{"content":"Second"},"finish_reason":null}]}

                data: [DONE]

                """;
        AtomicBoolean cancelled = new AtomicBoolean(false);
        List<StreamEvent> events = new ArrayList<>();

        parser.parse(
                new ByteArrayInputStream(sse.getBytes(StandardCharsets.UTF_8)),
                event -> {
                    events.add(event);
                    if (event instanceof StreamEvent.Delta) {
                        cancelled.set(true);
                    }
                },
                cancelled::get,
                () -> {},
                null);

        assertThat(events).containsExactly(new StreamEvent.Delta("First"));
    }

    @Test
    void skipsUsageOnlyEmptyChoicesChunksAndFailsOnEmptyZeroByteStream() {
        String sseWithUsageChunk = """
                data: {"choices":[{"delta":{"content":"Answer"},"finish_reason":"stop"}]}

                data: {"id":"chatcmpl-1","choices":[],"usage":{"prompt_tokens":10,"completion_tokens":2}}

                data: [DONE]

                """;

        List<StreamEvent> events = new ArrayList<>();
        parser.parse(
                new ByteArrayInputStream(sseWithUsageChunk.getBytes(StandardCharsets.UTF_8)),
                events::add,
                () -> false,
                () -> {},
                null);
        assertThat(events).containsExactly(
                new StreamEvent.Delta("Answer"),
                new StreamEvent.Completed("stop"));

        List<StreamEvent> emptyStreamEvents = new ArrayList<>();
        parser.parse(
                new ByteArrayInputStream(new byte[0]),
                emptyStreamEvents::add,
                () -> false,
                () -> {},
                null);
        assertThat(emptyStreamEvents).hasSize(1);
        assertThat(((StreamEvent.Failed) emptyStreamEvents.getFirst()).error().errorCode())
                .isEqualTo(AiProviderException.ErrorCode.NETWORK_ERROR);
    }

    @Test
    void mapsIoExceptionDuringReadToNetworkErrorUnlessCancelled() {
        InputStream failingStream = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Connection reset");
            }
        };

        List<StreamEvent> events = new ArrayList<>();
        parser.parse(failingStream, events::add, () -> false, () -> {}, null);
        assertThat(events).hasSize(1);
        assertThat(((StreamEvent.Failed) events.getFirst()).error().errorCode())
                .isEqualTo(AiProviderException.ErrorCode.NETWORK_ERROR);

        List<StreamEvent> cancelledEvents = new ArrayList<>();
        parser.parse(failingStream, cancelledEvents::add, () -> true, () -> {}, null);
        assertThat(cancelledEvents).isEmpty();
    }
}
