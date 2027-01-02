package io.github.instantask.infrastructure.ai;

import io.github.instantask.domain.model.ProviderId;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public record ProviderEndpointConfig(
        ProviderId providerId,
        URI baseUri,
        Map<String, String> defaultHeaders,
        boolean requiresApiKeyForModelList,
        Duration connectTimeout,
        Duration catalogTimeout,
        Duration chatResponseHeaderTimeout,
        Duration streamIdleTimeout
) {
    public static final URI OPENAI_BASE_URI = URI.create("https://api.openai.com/v1");
    public static final URI OPENROUTER_BASE_URI = URI.create("https://openrouter.ai/api/v1");
    public static final String DEFAULT_OPENROUTER_REFERER = "https://github.com/Lucas13868/InstantAsk";
    public static final String DEFAULT_OPENROUTER_TITLE = "InstantAsk";

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(15);
    public static final Duration DEFAULT_CATALOG_TIMEOUT = Duration.ofSeconds(20);
    public static final Duration DEFAULT_CHAT_RESPONSE_HEADER_TIMEOUT = Duration.ofSeconds(30);
    public static final Duration DEFAULT_STREAM_IDLE_TIMEOUT = Duration.ofSeconds(60);

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

    public ProviderEndpointConfig {
        Objects.requireNonNull(providerId, "providerId must not be null");
        Objects.requireNonNull(baseUri, "baseUri must not be null");
        validateUriScheme(baseUri);

        Objects.requireNonNull(defaultHeaders, "defaultHeaders must not be null");
        defaultHeaders = Map.copyOf(defaultHeaders);

        validatePositiveDuration(connectTimeout, "connectTimeout");
        validatePositiveDuration(catalogTimeout, "catalogTimeout");
        validatePositiveDuration(chatResponseHeaderTimeout, "chatResponseHeaderTimeout");
        validatePositiveDuration(streamIdleTimeout, "streamIdleTimeout");
    }

    public static ProviderEndpointConfig openAiDefault() {
        return new ProviderEndpointConfig(
                ProviderId.OPENAI,
                OPENAI_BASE_URI,
                Map.of(),
                true,
                DEFAULT_CONNECT_TIMEOUT,
                DEFAULT_CATALOG_TIMEOUT,
                DEFAULT_CHAT_RESPONSE_HEADER_TIMEOUT,
                DEFAULT_STREAM_IDLE_TIMEOUT);
    }

    public static ProviderEndpointConfig openRouterDefault() {
        return new ProviderEndpointConfig(
                ProviderId.OPENROUTER,
                OPENROUTER_BASE_URI,
                Map.of(
                        "HTTP-Referer", DEFAULT_OPENROUTER_REFERER,
                        "X-Title", DEFAULT_OPENROUTER_TITLE),
                false,
                DEFAULT_CONNECT_TIMEOUT,
                DEFAULT_CATALOG_TIMEOUT,
                DEFAULT_CHAT_RESPONSE_HEADER_TIMEOUT,
                DEFAULT_STREAM_IDLE_TIMEOUT);
    }

    public URI resolvePath(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new IllegalArgumentException("relativePath must not be null or blank");
        }
        String base = baseUri.toString();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String path = relativePath.trim();
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        return URI.create(base + "/" + path);
    }

    private static void validateUriScheme(URI uri) {
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null || host.isBlank()) {
            throw new IllegalArgumentException("baseUri must have a valid scheme and host: " + uri);
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        if ("https".equals(lowerScheme)) {
            return;
        }
        if ("http".equals(lowerScheme) && LOOPBACK_HOSTS.contains(host.toLowerCase(Locale.ROOT))) {
            return;
        }
        throw new IllegalArgumentException(
                "Only HTTPS endpoints are allowed for remote AI providers (HTTP is restricted to loopback): " + uri);
    }

    private static void validatePositiveDuration(Duration duration, String name) {
        Objects.requireNonNull(duration, name + " must not be null");
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
