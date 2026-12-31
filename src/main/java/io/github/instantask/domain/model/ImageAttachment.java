package io.github.instantask.domain.model;

import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public record ImageAttachment(byte[] data, String mediaType) {

    private static final Set<String> SUPPORTED_MEDIA_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp");

    public ImageAttachment {
        Objects.requireNonNull(data, "data must not be null");
        if (data.length == 0) {
            throw new IllegalArgumentException("Image attachment data must not be empty");
        }
        data = data.clone();

        if (mediaType == null || mediaType.isBlank()) {
            throw new IllegalArgumentException("mediaType must not be null or blank");
        }
        String normalized = mediaType.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_MEDIA_TYPES.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported image mediaType: " + mediaType);
        }
        mediaType = normalized;
    }

    @Override
    public byte[] data() {
        return data.clone();
    }

    public String toDataUri() {
        return "data:" + mediaType + ";base64," + Base64.getEncoder().encodeToString(data);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ImageAttachment that)) {
            return false;
        }
        return mediaType.equals(that.mediaType) && Arrays.equals(data, that.data);
    }

    @Override
    public int hashCode() {
        int result = mediaType.hashCode();
        result = 31 * result + Arrays.hashCode(data);
        return result;
    }

    @Override
    public String toString() {
        return "ImageAttachment[mediaType=" + mediaType + ", sizeBytes=" + data.length + "]";
    }
}
