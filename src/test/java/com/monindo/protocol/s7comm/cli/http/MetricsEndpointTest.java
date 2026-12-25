package com.monindo.protocol.s7comm.cli.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.server.IpNetwork;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Which peers may read the metrics. A peer of another host is not available on loopback, so this asks the rule. */
class MetricsEndpointTest {

    @Test
    void onlyThisComputerAndTheListMayRead() throws UnknownHostException {
        List<IpNetwork> list = List.of(new IpNetwork(InetAddress.getByName("192.0.2.0"), 24));
        assertThat(MetricsEndpoint.allows(List.of(), InetAddress.getByName("127.0.0.1"))).isTrue();
        assertThat(MetricsEndpoint.allows(List.of(), InetAddress.getByName("::1"))).isTrue();
        assertThat(MetricsEndpoint.allows(List.of(), InetAddress.getByName("192.0.2.7"))).isFalse();
        assertThat(MetricsEndpoint.allows(list, InetAddress.getByName("192.0.2.7"))).isTrue();
        assertThat(MetricsEndpoint.allows(list, InetAddress.getByName("198.51.100.7"))).isFalse();
    }

    /**
     * In another JVM, because the JDK reads the setting once in each JVM, and another test may have made a server
     * before.
     */
    @Test
    void aClientThatStallsDoesNotBlockTheOthers() throws Exception {
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
                System.getProperty("java.class.path"), Stalled.class.getName())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            assertThat(new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip())
                    .isEqualTo("200");
        } finally {
            p.destroyForcibly();
        }
    }

    /** One client that sends half a request, then a second one that asks for the metrics. */
    static final class Stalled {

        private Stalled() {
        }

        public static void main(String[] args) throws Exception {
            try (MetricsEndpoint e = MetricsEndpoint.start(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), List.of(), () -> "x 1\n");
                    Socket stalled = new Socket(e.address().getAddress(), e.address().getPort());
                    HttpClient client = HttpClient.newHttpClient()) {
                stalled.getOutputStream().write("GET /met".getBytes(StandardCharsets.US_ASCII));
                stalled.getOutputStream().flush();
                Thread.sleep(300);
                System.out.println(client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                        + e.address().getPort() + "/metrics")).timeout(Duration.ofSeconds(3L * RequestTimeout.SECONDS))
                        .build(), HttpResponse.BodyHandlers.discarding()).statusCode());
            }
            System.exit(0);
        }
    }
}
