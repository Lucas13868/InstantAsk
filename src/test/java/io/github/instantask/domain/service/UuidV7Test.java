package io.github.instantask.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class UuidV7Test {

    @Test
    void generatesRfc9562CompliantUuidV7WithEmbeddedUnixTimestamp() {
        long epochMillis = 1_767_052_800_123L; // 2025-12-30T00:00:00.123Z
        Clock fixedClock = Clock.fixed(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC);
        UuidV7Generator generator = new UuidV7Generator(fixedClock, new Random(42L));

        UUID uuid = generator.next();

        assertThat(uuid.version()).isEqualTo(7);
        assertThat(uuid.variant()).isEqualTo(2);

        long extractedTimestamp = uuid.getMostSignificantBits() >>> 16;
        assertThat(extractedTimestamp).isEqualTo(epochMillis);
    }

    @Test
    void guaranteesStrictBinaryMonotonicityAndUniquenessUnderFixedClockIncludingCounterRollover() {
        long epochMillis = 1_767_052_800_000L;
        Clock fixedClock = Clock.fixed(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC);
        UuidV7Generator generator = new UuidV7Generator(fixedClock, new Random(12345L));

        // 5000 exceeds the 12-bit rand_a space (4096), exercising monotonic rollover.
        int count = 5_000;
        Set<UUID> seen = new HashSet<>(count);
        byte[] previousBytes = null;

        for (int i = 0; i < count; i++) {
            UUID current = generator.next();
            assertThat(current.version()).isEqualTo(7);
            assertThat(current.variant()).isEqualTo(2);
            assertThat(seen.add(current)).as("UUID at index %d must be unique", i).isTrue();

            byte[] currentBytes = UuidBytes.toBytes(current);
            if (previousBytes != null) {
                assertThat(Arrays.compareUnsigned(previousBytes, currentBytes))
                        .as("UUID bytes must be strictly increasing at index %d", i)
                        .isLessThan(0);
            }
            previousBytes = currentBytes;
        }
    }

    @Test
    void maintainsMonotonicOrderWhenClockAdvancesAndWhenClockRegressesSlightly() {
        AtomicLong nowMillis = new AtomicLong(1_767_052_800_500L);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.ofEpochMilli(nowMillis.get());
            }
        };

        UuidV7Generator generator = new UuidV7Generator(mutableClock, new Random(99L));

        UUID first = generator.next();
        nowMillis.addAndGet(10);
        UUID second = generator.next();
        nowMillis.addAndGet(-50); // simulated clock regression
        UUID third = generator.next();

        assertThat(Arrays.compareUnsigned(UuidBytes.toBytes(first), UuidBytes.toBytes(second))).isLessThan(0);
        assertThat(Arrays.compareUnsigned(UuidBytes.toBytes(second), UuidBytes.toBytes(third))).isLessThan(0);
        assertThat(third.version()).isEqualTo(7);
        assertThat(third.variant()).isEqualTo(2);
    }

    @Test
    void roundTripsUuidTo16BigEndianBytesAndValidatesInvalidInput() {
        UUID original = UUID.fromString("019415a0-1234-7abc-8def-0123456789ab");

        byte[] bytes = UuidBytes.toBytes(original);
        assertThat(bytes).hasSize(16);
        assertThat(bytes[0]).isEqualTo((byte) 0x01);
        assertThat(bytes[1]).isEqualTo((byte) 0x94);
        assertThat(bytes[15]).isEqualTo((byte) 0xAB);

        UUID restored = UuidBytes.fromBytes(bytes);
        assertThat(restored).isEqualTo(original);

        assertThatThrownBy(() -> UuidBytes.toBytes(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UuidBytes.fromBytes(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UuidBytes.fromBytes(new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UuidBytes.fromBytes(new byte[15]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UuidBytes.fromBytes(new byte[17]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullClockOrRandomGenerator() {
        assertThatThrownBy(() -> new UuidV7Generator(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new UuidV7Generator(Clock.systemUTC(), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void remainsThreadSafeAndGeneratesUniqueValidUuidsUnderConcurrentFixedClockCalls() throws Exception {
        Clock fixedClock = Clock.fixed(Instant.ofEpochMilli(1_767_052_800_000L), ZoneOffset.UTC);
        UuidV7Generator generator = new UuidV7Generator(fixedClock);

        int threads = 8;
        int perThread = 1_000;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<Future<List<UUID>>> futures = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                Callable<List<UUID>> task = () -> {
                    ready.countDown();
                    start.await();
                    List<UUID> batch = new ArrayList<>(perThread);
                    for (int i = 0; i < perThread; i++) {
                        batch.add(generator.next());
                    }
                    return batch;
                };
                futures.add(executor.submit(task));
            }

            ready.await();
            start.countDown();

            Set<UUID> all = new HashSet<>(threads * perThread);
            for (Future<List<UUID>> future : futures) {
                for (UUID uuid : future.get()) {
                    assertThat(uuid.version()).isEqualTo(7);
                    assertThat(uuid.variant()).isEqualTo(2);
                    assertThat(all.add(uuid)).as("Concurrent UUID must be unique").isTrue();
                }
            }
            assertThat(all).hasSize(threads * perThread);
        }
    }
}
