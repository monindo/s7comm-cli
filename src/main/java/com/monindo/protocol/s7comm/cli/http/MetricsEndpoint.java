package com.monindo.protocol.s7comm.cli.http;

import com.monindo.protocol.s7comm.server.IpNetwork;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * The {@code /metrics} endpoint of {@code serve}: the counters as Prometheus text, on the HTTP server of the JDK. It
 * answers GET and HEAD of {@code /metrics} only, has no authentication and changes nothing. It answers this computer
 * and the addresses of its allow-list; any other peer gets 403. One thread answers the requests, one at a time; a
 * client that does not send its request in {@link RequestTimeout#SECONDS} s is disconnected. The caller chooses the
 * address; there is no default.
 */
public final class MetricsEndpoint implements AutoCloseable {

    /** The media type of the Prometheus text format. */
    public static final String CONTENT_TYPE = "text/plain; version=0.0.4; charset=utf-8";

    private static final int BACKLOG = 8;
    /** The bytes of a request body read and dropped at most; a longer body ends the connection. */
    private static final int DRAINED_BODY = 4096;

    private final HttpServer server;
    private final ExecutorService executor;

    private MetricsEndpoint(HttpServer server, ExecutorService executor) {
        this.server = server;
        this.executor = executor;
    }

    /**
     * Opens the endpoint.
     *
     * @param address the address and port to listen on
     * @param readers the addresses that may read, besides loopback
     * @param body makes the text of each answer
     * @return the endpoint, listening
     * @throws IOException if the address cannot be bound
     */
    public static MetricsEndpoint start(InetSocketAddress address, List<IpNetwork> readers, Supplier<String> body)
            throws IOException {
        Objects.requireNonNull(body, "body");
        List<IpNetwork> allowed = List.copyOf(readers);
        RequestTimeout.apply();
        HttpServer server = HttpServer.create(Objects.requireNonNull(address, "address"), BACKLOG);
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "s7-serve-metrics");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext("/", exchange -> answer(exchange, allowed, body));
        server.start();
        return new MetricsEndpoint(server, executor);
    }

    /** Whether a peer may read: this computer, or an address of the allow-list. */
    static boolean allows(List<IpNetwork> readers, InetAddress peer) {
        return peer.isLoopbackAddress() || readers.stream().anyMatch(n -> n.contains(peer));
    }

    private static void answer(HttpExchange exchange, List<IpNetwork> readers, Supplier<String> body)
            throws IOException {
        try (exchange; InputStream in = exchange.getRequestBody()) {
            in.readNBytes(DRAINED_BODY);
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            if (!allows(readers, exchange.getRemoteAddress().getAddress())) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            String method = exchange.getRequestMethod();
            if (!"/metrics".equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            byte[] text = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", CONTENT_TYPE);
            if ("HEAD".equals(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, text.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(text);
            }
        }
    }

    /** The address that the endpoint listens on: with the port chosen by the system when 0 was given. */
    public InetSocketAddress address() {
        return server.getAddress();
    }

    /** Stops the endpoint at once. Idempotent. */
    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
