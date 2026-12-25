package com.monindo.protocol.s7comm.cli.serve;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.TestCpu;
import com.monindo.protocol.s7comm.client.S7Client;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The simulated CPU of a configuration file: its sources, its writes, and its kept values. */
@Timeout(90)
class ServeTest {

    private static final String HEAD = "{\"schema\": \"s7comm-serve/1\", \"network\": {\"port\": 0}, ";

    @TempDir
    private Path dir;
    private final List<String> notes = Collections.synchronizedList(new ArrayList<>());
    private final List<Map<String, Object>> audit = Collections.synchronizedList(new ArrayList<>());
    private final List<Map<String, Object>> writes = Collections.synchronizedList(new ArrayList<>());
    private boolean auditFails;

    private Path file(String text) throws IOException {
        return Files.writeString(dir.resolve("serve.json"), text);
    }

    private Serve serve(String text, boolean readOnly) throws IOException {
        return new Serve(ServeConfig.load(file(text)), readOnly, new Serve.Login(Optional.empty(), new KeptCertificate()),
                new Serve.Sinks(notes::add, e -> {
        }, line -> {
            if (auditFails) {
                throw new IOException("full");
            }
            audit.add(line);
        }, writes::add));
    }

    private Serve started(String text) throws IOException {
        Serve s = serve(text, false);
        s.start(new StdinLines(new ByteArrayInputStream(new byte[0])));
        return s;
    }

    private static S7Client client(Serve s) {
        return S7Client.builder("127.0.0.1").port(s.address().getPort()).build();
    }

    private static S7Value read(S7Client c, String address) {
        return c.read(S7Address.parse(address)).toCompletableFuture().join();
    }

    private static void write(S7Client c, String address, S7Value value) {
        c.write(S7Address.parse(address), value).toCompletableFuture().join();
    }

    private static void eventually(java.util.function.BooleanSupplier ok) throws InterruptedException {
        for (int i = 0; i < 100 && !ok.getAsBoolean(); i++) {
            TimeUnit.MILLISECONDS.sleep(50);
        }
        assertThat(ok.getAsBoolean()).isTrue();
    }

    @Test
    void theSourcesGiveTheValues() throws Exception {
        Files.writeString(dir.resolve("a.json"), "{\"v\": [1.0, 2], \"t\": \"a b\"}");
        Files.writeString(dir.resolve("a.txt"), " 5, 6\n");
        HttpServer web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1);
        web.createContext("/", x -> {
            byte[] body = "42\n".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(x.getRequestURI().getPath().equals("/ok") ? 200 : 500, body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        web.start();
        String url = "http://127.0.0.1:" + web.getAddress().getPort();
        try (Serve s = started(HEAD + """
                "identity": {"orderNumber": "6ES7 000", "firmware": "1.2.3"}, "dataBlocks": {"9": 100}, "values": [
                {"name": "a", "address": "DB1.DBW0:INT[2]", "source": {"file": "a.json", "pointer": "/v"}},
                {"name": "b", "address": "DB1.DBB10:STRING[5]", "source": {"file": "a.json", "pointer": "/t"}},
                {"name": "c", "address": "DB1.DBW20:INT[2]", "source": {"file": "a.txt"}},
                {"name": "d", "address": "MW0:INT", "statusBit": "M10.0", "source": {"http": "%s/ok"}},
                {"name": "e", "address": "MW2:INT", "statusBit": "M10.1", "source": {"http": "%s/no"}},
                {"name": "f", "address": "DB1.DBD30:REAL", "source": {"fixed": 1.5}},
                {"name": "g", "address": "DB1.DBD34:REAL", "source": {"generator": "ramp", "min": 3, "max": 4}},
                {"name": "h", "address": "C2:COUNTER", "source": {"fixed": 12}},
                {"name": "i", "address": "T1:TIMER", "source": {"fixed": "2s"}},
                {"name": "k", "address": "MB20", "source": {"file": "none"}},
                {"name": "l", "address": "DB1.DBW50:INT"}]}""".formatted(url, url)); S7Client c = client(s)) {
            eventually(() -> s.metrics().contains("source_up{name=\"d\"} 1") && s.metrics().contains("{name=\"e\"} 0"));
            eventually(() -> read(c, "DB1.DBW20:INT[2]").elements().equals(List.of(5L, 6L)));
            assertThat(read(c, "DB1.DBW0:INT[2]").elements()).containsExactly(1L, 2L);
            assertThat(read(c, "DB1.DBB10:STRING[5]").asText()).isEqualTo("a b");
            assertThat(read(c, "MW0:INT").asLong()).isEqualTo(42);
            assertThat(read(c, "M10.0:BOOL[2]").elements()).containsExactly(true, false);
            assertThat(read(c, "DB1.DBD30:REAL").asDouble()).isEqualTo(1.5);
            assertThat(read(c, "DB1.DBD34:REAL").asDouble()).isEqualTo(3);
            assertThat(read(c, "C2:COUNTER").asLong()).isEqualTo(12);
            assertThat(read(c, "T1:TIMER").asDuration()).isEqualTo(Duration.ofSeconds(2));
            assertThat(read(c, "DB9.DBB99").asLong()).isZero();
            assertThat(notes).anyMatch(n -> n.contains("HTTP status 500")).anyMatch(n -> n.contains("does not exist"));
            assertThat(s.metrics()).contains("s7_serve_source_failures_total{name=\"e\"} 1", "s7_serve_events_total");
            // Without writes in the file, nobody can write.
            assertThatThrownBy(() -> write(c, "DB1.DBW50:INT", S7Value.int16(1))).isInstanceOf(CompletionException.class);
        } finally {
            web.stop(0);
        }
    }

    private String writable(String more) {
        return HEAD + "\"writes\": {\"allowFrom\": [\"127.0.0.0/8\"]}, " + more + "\"values\": ["
                + "{\"name\": \"open\", \"address\": \"DB1.DBW2:INT\", \"writable\": true, \"source\": {\"fixed\": 7}},"
                + "{\"name\": \"next\", \"address\": \"DB1.DBW4:INT\", \"writable\": true},"
                + "{\"name\": \"bit\", \"address\": \"DB1.DBX6.1\", \"writable\": true},"
                + "{\"name\": \"closed\", \"address\": \"DB1.DBW8:INT\"}]}";
    }

    @Test
    void aClientWritesOnlyTheWritableValues() throws Exception {
        try (Serve s = started(writable("")); S7Client c = client(s)) {
            assertThat(s.writes()).isTrue();
            write(c, "DB1.DBW2:INT", S7Value.int16(8));
            write(c, "DB1.DBW2:INT[2]", S7Value.of(S7Type.INT, 9, 10));
            write(c, "DB1.DBX6.1", S7Value.bool(true));
            eventually(() -> writes.size() == 4);
            assertThat(writes.get(0)).containsEntry("name", "open").containsEntry("value", 8L)
                    .containsEntry("client", "127.0.0.1");
            assertThat(audit).hasSize(3);
            assertThat(audit.get(1)).containsEntry("names", List.of("open", "next"));
            // The octet before, the bit beside, the value after, and one that is not writable.
            for (String a : List.of("DB1.DBB1", "DB1.DBX6.0", "DB1.DBB6", "DB1.DBD4", "DB1.DBW8:INT")) {
                S7Address address = S7Address.parse(a);
                assertThatThrownBy(() -> write(c, a, S7Value.of(address.type(), address.type() == S7Type.BOOL ? true : 1)))
                        .as(a).isInstanceOf(CompletionException.class);
            }
            auditFails = true;
            assertThatThrownBy(() -> write(c, "DB1.DBW2:INT", S7Value.int16(1))).isInstanceOf(CompletionException.class);
            assertThat(read(c, "DB1.DBW0:INT[5]").elements()).containsExactly(0L, 9L, 10L, 512L, 0L);
            assertThat(s.metrics()).contains("{result=\"accepted\"} 3", "{result=\"refused\"} 6");
        }
        try (Serve s = started(writable("").replace("127.0.0.0/8", "192.0.2.1")); S7Client c = client(s)) {
            assertThatThrownBy(() -> write(c, "DB1.DBW2:INT", S7Value.int16(1))).isInstanceOf(CompletionException.class);
            assertThat(notes).anyMatch(n -> n.contains("writes.allowFrom does not list the client"));
        }
        try (Serve s = serve(writable(""), true)) {
            assertThat(s.writes()).isFalse();
        }
    }

    @Test
    void theWrittenValuesStayForTheNextStart() throws Exception {
        String text = writable("\"stateDir\": \"kept\", ");
        try (Serve s = started(text); S7Client c = client(s)) {
            write(c, "DB1.DBW2:INT", S7Value.int16(8));
            write(c, "DB1.DBX6.1", S7Value.bool(true));
        }
        Path kept = dir.resolve("kept").resolve("values.json");
        assertThat(kept).content().contains("DB1.DBB2:BYTE[2]");
        try (Serve s = started(text); S7Client c = client(s)) {
            assertThat(read(c, "DB1.DBW2:INT").asLong()).isEqualTo(8);
            assertThat(read(c, "DB1.DBX6.1").asBoolean()).isTrue();
        }
        Files.writeString(kept, "{\"schema\": \"s7comm-cli/serve-state/1\", \"values\": {\"open\": {\"address\": "
                + "\"DB1.DBB2:BYTE[2]\", \"value\": [1]}}}");
        try (Serve s = started(text); S7Client c = client(s)) {
            assertThat(notes).anyMatch(n -> n.contains("the kept values cannot be read"));
            assertThat(read(c, "DB1.DBW2:INT").asLong()).isEqualTo(7);
        }
    }

    @Test
    void theStandardInputGivesValues() throws Exception {
        String text = HEAD + "\"values\": [{\"name\": \"in\", \"address\": \"MW0:INT\", \"source\": {\"stdin\": true}}, "
                + "{\"name\": \"no\", \"address\": \"MW2:INT\"}]}";
        String lines = "\n{\"name\": \"in\", \"value\": 3}\n{\"name\": \"no\", \"value\": 3}\nx\n{\"name\": \"in\"}\n"
                + "{\"name\": \"in\", \"value\": 70000}\n" + "y".repeat(70_000) + "\n{\"name\": \"in\", \"value\": 4}";
        try (Serve s = serve(text, false)) {
            s.start(new StdinLines(new ByteArrayInputStream(lines.getBytes(StandardCharsets.UTF_8))));
            try (S7Client c = client(s)) {
                eventually(() -> read(c, "MW0:INT").asLong() == 4);
            }
        }
        assertThat(notes).filteredOn(n -> n.startsWith("standard input: ")).hasSize(5);
    }

    @Test
    void aMistakeInTheFileStopsTheCommand() throws Exception {
        String v = "\"name\": \"a\", \"address\": \"MW0:INT\"";
        Map<String, String> wrong = new LinkedHashMap<>();
        wrong.put("", "1 to 1000");
        wrong.put("{\"name\": \"a\"}", "an address, or a variable and its type");
        wrong.put("{\"name\": \"1\", \"address\": \"MW0\"}", "a name starts with a letter");
        wrong.put("{\"name\": \"a\", \"address\": \"x\"}", "address: ");
        wrong.put("{" + v + ", \"more\": 1}", "unknown key: values[0].more");
        wrong.put("{" + v + ", \"statusBit\": \"MW4\"}", "statusBit must be one bit");
        wrong.put("{" + v + ", \"statusBit\": \"M1.0\"}", "another value uses a part");
        wrong.put("{" + v + "}, {" + v + "}", "two values have the name a");
        wrong.put("{" + v + "}, {\"name\": \"b\", \"address\": \"MB1\"}", "another value uses a part");
        wrong.put("{" + v + ", \"source\": {}}", "a source has one of");
        wrong.put("{" + v + ", \"source\": {\"fixed\": 1, \"file\": \"x\"}}", "unknown key");
        wrong.put("{" + v + ", \"source\": {\"stdin\": false}}", "stdin must be true");
        wrong.put("{" + v + ", \"source\": {\"file\": \"x\", \"pointer\": \"y\"}}", "JSON pointer");
        wrong.put("{" + v + ", \"source\": {\"file\": \"x\", \"every\": \"1ms\"}}", "out of its range");
        wrong.put("{" + v + ", \"source\": {\"http\": \"ftp://x/\"}}", "http needs");
        wrong.put("{" + v + ", \"source\": {\"http\": \"http://u:p@x/\"}}", "http needs");
        wrong.put("{" + v + ", \"source\": {\"http\": \"a b\"}}", "not a URL");
        wrong.put("{" + v + ", \"source\": {\"generator\": \"x\"}}", "generator must be");
        wrong.put("{" + v + ", \"source\": {\"generator\": \"sine\", \"min\": 2}}", "min must not be larger");
        wrong.put("{" + v + ", \"writable\": true, \"source\": {\"file\": \"x\"}}", "a writable value has a fixed source");
        wrong.put("{\"name\": \"a\", \"address\": \"MB0:STRING[4]\", \"source\": {\"generator\": \"sine\"}}", "needs a number");
        for (Map.Entry<String, String> e : wrong.entrySet()) {
            Path f = file(HEAD + "\"values\": [" + e.getKey() + "]}");
            assertThatThrownBy(() -> ServeConfig.load(f)).as(e.getKey()).isInstanceOf(CliException.class)
                    .hasMessageContaining(e.getValue());
        }
        for (String top : List.of("\"network\": {\"bind\": \"localhost\"}", "\"writes\": {\"allowFrom\": [\"x/8\"]}",
                "\"dataBlocks\": {\"0\": 1}", "\"dataBlocks\": {\"1\": 0}", "\"network\": {\"allowFrom\": [\"192.0.2.0/99\"]}")) {
            Path f = file("{\"schema\": \"s7comm-serve/1\", " + top + ", \"values\": [{" + v + "}]}");
            assertThatThrownBy(() -> ServeConfig.load(f)).as(top).isInstanceOf(CliException.class);
        }
        assertThatThrownBy(() -> serve(HEAD + "\"values\": [{" + v + ", \"source\": {\"fixed\": \"x\"}}]}", false))
                .hasMessageContaining("does not go with MW0:INT");
        assertThatThrownBy(() -> serve(HEAD + "\"values\": [{\"name\": \"a\", \"address\": \"MB65535:BYTE[9]\"}]}", false))
                .isInstanceOf(CliException.class);
    }

    @Test
    void theGeneratorsStayInTheirRange() {
        SplittableRandom random = new SplittableRandom(1);
        for (ServeConfig.Signal signal : ServeConfig.Signal.values()) {
            ServeConfig.Source.Generated g = new ServeConfig.Source.Generated(signal, -2, 2, 5, Duration.ofSeconds(1));
            for (int n = 0; n < 20; n++) {
                assertThat(Double.parseDouble(Signals.word(g, S7Type.REAL, n, random))).isBetween(-2.0, 2.0);
                assertThat(Long.parseLong(Signals.word(g, S7Type.INT, n, random))).isBetween(-2L, 2L);
                assertThat(Signals.word(g, S7Type.BOOL, n, random)).isIn("true", "false");
            }
        }
        ServeConfig.Source.Generated flat = new ServeConfig.Source.Generated(ServeConfig.Signal.TOGGLE, 1, 1, 2,
                Duration.ofSeconds(1));
        assertThat(Signals.word(flat, S7Type.BOOL, 0, random)).isEqualTo("true");
    }

    @Test
    void jsonPointersFollowTheirRules() {
        Object d = Map.of("a/b", List.of(1L, Map.of("~", "x")), "", "empty");
        assertThat(JsonPointer.get(d, "/a~1b/1/~0")).contains("x");
        assertThat(JsonPointer.get(d, "/")).contains("empty");
        assertThat(JsonPointer.get(d, "")).contains(d);
        for (String p : List.of("/a~1b/01", "/a~1b/2", "/a~1b/x", "/a~1b/0/x", "/none")) {
            assertThat(JsonPointer.get(d, p)).as(p).isEmpty();
        }
        assertThat(JsonPointer.valid("/a~2")).isFalse();
        assertThat(JsonPointer.valid("/a~")).isFalse();
    }

    @Test
    void theCommandChecksServesAndLoadsAgain() throws Exception {
        try (TestCpu cpu = new TestCpu(dir.resolve("cpu"))) {
            String good = HEAD + "\"values\": [{\"name\": \"a\", \"address\": \"MW0:INT\", \"source\": {\"generator\": "
                    + "\"sine\"}}, {\"name\": \"b\", \"address\": \"MW2:INT\", \"source\": {\"file\": \"none\"}}]}";
            String f = file(good).toString();
            TestCpu.Run check = cpu.run("serve", f, "--check");
            assertThat(check.code()).isEqualTo(6);
            assertThat(check.out()).contains("\"failedSources\": [", "\"b\"");
            assertThat(cpu.run("serve", f, "--metrics-allow-from", "192.0.2.1").code()).isEqualTo(2);
            assertThat(cpu.run("serve", f, "--metrics", "0.0.0.0:0").err()).contains("needs --metrics-allow-from");
            assertThat(cpu.run("serve", f, "--metrics", "nothing").code()).isEqualTo(2);
            assertThat(cpu.run("serve", f, "--metrics", "127.0.0.1:" + cpu.port(), "--for", "1s").err())
                    .contains("cannot give metrics");
            Thread editor = Thread.ofVirtual().start(() -> {
                try {
                    TimeUnit.MILLISECONDS.sleep(500);
                    file("broken");
                    TimeUnit.MILLISECONDS.sleep(3_000);
                    file(good.replace("MW2:INT", "MW4:INT").replace("none", "serve.json"));
                } catch (IOException | InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            TestCpu.Run r = cpu.run("serve", f, "--watch-config", "--metrics", "127.0.0.1:0", "--for", "7s");
            editor.join();
            assertThat(r.code()).as(r.err()).isZero();
            assertThat(r.err()).contains("every write is refused", "the old configuration stays", "metrics on http://");
            assertThat(r.err().lines().filter(l -> l.startsWith("serving 2 value(s)"))).hasSize(2);
            Files.writeString(Path.of(f), good.replace("\"port\": 0", "\"port\": " + cpu.port()));
            assertThat(cpu.run("serve", f).err()).contains("cannot listen");
        }
    }
}
