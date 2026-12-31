package io.github.instantask.infrastructure.ai;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LocalAiMockServer implements AutoCloseable {

    private final HttpServer server;
    private final ExecutorService executor;
    private final List<CapturedRequest> requests = new CopyOnWriteArrayList<>();

    public LocalAiMockServer() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.server.setExecutor(executor);
        this.server.start();
    }

    public URI baseUri(String basePath) {
        String normalized = basePath.startsWith("/") ? basePath : "/" + basePath;
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + normalized);
    }

    public void on(String path, HttpHandler handler) {
        server.createContext(path, exchange -> {
            CapturedRequest captured = capture(exchange);
            requests.add(captured);
            handler.handle(exchange);
        });
    }

    public List<CapturedRequest> requests() {
        return List.copyOf(requests);
    }

    public static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static CapturedRequest capture(HttpExchange exchange) throws IOException {
        byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
        String body = new String(bodyBytes, StandardCharsets.UTF_8);
        Map<String, List<String>> normalizedHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        exchange.getRequestHeaders().forEach((k, v) -> normalizedHeaders.put(k, List.copyOf(v)));
        return new CapturedRequest(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                normalizedHeaders,
                body);
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    public record CapturedRequest(
            String method,
            String path,
            Map<String, List<String>> headers,
            String body
    ) {
        public String firstHeader(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))
                        && !entry.getValue().isEmpty()) {
                    return entry.getValue().getFirst();
                }
            }
            return null;
        }
    }
}
