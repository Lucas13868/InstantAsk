package io.github.instantask.domain.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Generates RFC 9562 UUIDv7 identifiers using a 12-bit monotonic sub-millisecond counter
 * (Section 6.2, Method 1) to guarantee strict unsigned big-endian ordering.
 */
public final class UuidV7Generator {

    private static final int COUNTER_MAX = 0x0FFF;
    private static final int INITIAL_COUNTER_BOUND = 1 << 11;
    private static final long TIMESTAMP_MASK = 0xFFFF_FFFF_FFFFL;
    private static final long VERSION_7_BITS = 0x7000L;
    private static final long VARIANT_MASK = 0x3FFF_FFFF_FFFF_FFFFL;
    private static final long VARIANT_RFC9562_BITS = 0x8000_0000_0000_0000L;

    private final Clock clock;
    private final RandomGenerator random;

    private long lastTimestampMs = -1L;
    private int counter = 0;

    public UuidV7Generator(Clock clock) {
        this(clock, new SecureRandom());
    }

    public UuidV7Generator(Clock clock, RandomGenerator random) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.random = Objects.requireNonNull(random, "random must not be null");
    }

    public synchronized UUID next() {
        long nowMs = clock.millis();
        if (nowMs < 0) {
            throw new IllegalStateException("Clock epoch milliseconds must be non-negative: " + nowMs);
        }

        if (nowMs > lastTimestampMs) {
            lastTimestampMs = nowMs;
            counter = random.nextInt(INITIAL_COUNTER_BOUND);
        } else {
            counter++;
            if (counter > COUNTER_MAX) {
                lastTimestampMs++;
                counter = 0;
            }
        }

        long msb = ((lastTimestampMs & TIMESTAMP_MASK) << 16)
                | VERSION_7_BITS
                | (counter & COUNTER_MAX);
        long lsb = (random.nextLong() & VARIANT_MASK) | VARIANT_RFC9562_BITS;

        return new UUID(msb, lsb);
    }
}
