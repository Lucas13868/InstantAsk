package io.github.instantask.domain.service;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.UUID;

public final class UuidBytes {

    public static final int BYTE_LENGTH = 16;

    private UuidBytes() {
    }

    public static byte[] toBytes(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid must not be null");
        ByteBuffer buffer = ByteBuffer.allocate(BYTE_LENGTH);
        buffer.putLong(uuid.getMostSignificantBits());
        buffer.putLong(uuid.getLeastSignificantBits());
        return buffer.array();
    }

    public static UUID fromBytes(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes must not be null");
        if (bytes.length != BYTE_LENGTH) {
            throw new IllegalArgumentException(
                    "UUID byte array must be exactly " + BYTE_LENGTH + " bytes, got " + bytes.length);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        long mostSignificantBits = buffer.getLong();
        long leastSignificantBits = buffer.getLong();
        return new UUID(mostSignificantBits, leastSignificantBits);
    }
}
