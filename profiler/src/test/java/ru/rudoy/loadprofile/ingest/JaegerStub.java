package ru.rudoy.loadprofile.ingest;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Мини-сервер Jaeger для тестов: помнит пришедшие запросы и раздаёт
 * заранее заданные ответы по очереди; последний ответ повторяется.
 */
final class JaegerStub implements AutoCloseable {

    private final HttpServer server;
    private final List<URI> requestUris = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile List<String> bodies = List.of("{\"result\":{\"resourceSpans\":[]}}");
    private volatile Function<URI, String> responder;

    JaegerStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort() + "/";
    }

    URI lastRequestUri() {
        return requestUris.getLast();
    }

    List<URI> requestUris() {
        return List.copyOf(requestUris);
    }

    void respondWith(int status, String body) {
        this.status = status;
        this.bodies = List.of(body);
    }

    /** Ответы раздаются по очереди, последний повторяется. */
    void respondSequentiallyWith(int status, String... bodies) {
        this.status = status;
        this.bodies = List.of(bodies);
    }

    /** Ответ выбирается по запросу: так заглушка различает половины окна. */
    void respondByRequest(Function<URI, String> responder) {
        this.status = 200;
        this.responder = responder;
    }

    private void handle(HttpExchange exchange) throws IOException {
        requestUris.add(exchange.getRequestURI());
        String body = responder != null
                ? responder.apply(exchange.getRequestURI())
                : bodies.get(Math.min(requestUris.size() - 1, bodies.size() - 1));
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        exchange.getResponseBody().write(payload);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
