package com.monindo.protocol.s7comm.cli.serve;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.TestCpu;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The simulated CPU of a configuration file whose values are variables with names. */
@Timeout(90)
class NamedServeTest {

    private static final String VALUES = """
            "values": [
            {"name": "level", "variable": "Tank.level", "type": "REAL", "statusBit": "Tank.levelOk",
             "source": {"file": "level.txt", "every": "1s"}},
            {"name": "setpoint", "variable": "Tank.setpoint", "type": "INT", "writable": true, "source": {"fixed": 7}},
            {"name": "counts", "variable": "Tank.counts", "type": "INT[3]", "writable": true},
            {"name": "recipe", "variable": "\\"Line 1\\".recipe.name", "type": "STRING[8]", "writable": true},
            {"name": "labels", "variable": "\\"Line 1\\".labels", "type": "STRING[4][2]", "source": {"fixed": ["a", "b"]}},
            {"name": "start", "variable": "Start", "type": "BOOL", "writable": true},
            {"name": "closed", "variable": "Tank.closed", "type": "INT"}]}""";

    @TempDir
    private Path dir;
    private final List<String> notes = Collections.synchronizedList(new ArrayList<>());
    private final List<Map<String, Object>> audit = Collections.synchronizedList(new ArrayList<>());
    private final List<Map<String, Object>> writes = Collections.synchronizedList(new ArrayList<>());
    private boolean auditFails;
    private Optional<String> password = Optional.empty();
    private KeptCertificate certificate = new KeptCertificate();

    private static String head(String network, String more) {
        return "{\"schema\": \"s7comm-serve/1\", \"network\": {\"port\": 0" + network + "}, " + more;
    }

    private static String writable(String more) {
        return head("", "\"writes\": {\"allowFrom\": [\"127.0.0.0/8\"]}, " + more) + VALUES;
    }

    private Path file(String text) throws IOException {
        return Files.writeString(dir.resolve("serve.json"), text);
    }

    private Serve serve(String text, boolean readOnly) throws IOException {
        return new Serve(ServeConfig.load(file(text)), readOnly, new Serve.Login(password, certificate),
                new Serve.Sinks(notes::add, e -> {
                }, line -> {
                    if (auditFails) {
                        throw new IOException("full");
                    }
                    audit.add(line);
                }, writes::add));
    }

    private Serve started(String text, boolean readOnly) throws IOException {
        Serve s = serve(text, readOnly);
        s.start(new StdinLines(new ByteArrayInputStream(new byte[0])));
        return s;
    }

    private static String pin(Serve s) {
        return s.notes().get(0).replace("certificate ", "");
    }

    private S7PlusClient client(Serve s) {
        S7PlusClient.Builder b = S7PlusClient.builder("127.0.0.1").port(s.address().getPort()).trustCertificate(pin(s))
                .allowUncheckedWrites(true);
        password.ifPresent(p -> b.password(p.toCharArray()));
        return b.build();
    }

    private static S7Value read(S7PlusClient c, String name) {
        return c.read(name).toCompletableFuture().join();
    }

    private static void write(S7PlusClient c, String name, S7Value value) {
        c.write(name, value).toCompletableFuture().join();
    }

    private static void refused(S7PlusClient c, String name, S7Value value) {
        assertThatThrownBy(() -> write(c, name, value)).as(name).isInstanceOf(CompletionException.class);
    }

    private static void eventually(BooleanSupplier ok) throws InterruptedException {
        for (int i = 0; i < 100 && !ok.getAsBoolean(); i++) {
            TimeUnit.MILLISECONDS.sleep(50);
        }
        assertThat(ok.getAsBoolean()).isTrue();
    }

    @Test
    void clientsReadTheSourcesByName() throws Exception {
        try (Serve s = started(head("", "") + VALUES, false); S7PlusClient c = client(s)) {
            assertThat(s.writes()).isFalse();
            eventually(() -> notes.stream().anyMatch(n -> n.startsWith("level: the source failed")));
            assertThat(read(c, "Tank.levelOk").asBoolean()).isFalse();
            Files.writeString(dir.resolve("level.txt"), "2.5\n");
            eventually(() -> read(c, "Tank.level").asDouble() == 2.5);
            eventually(() -> read(c, "Tank.levelOk").asBoolean());
            assertThat(read(c, "Tank.setpoint").asLong()).isEqualTo(7);
            assertThat(read(c, "\"Line 1\".labels").elements()).containsExactly("a", "b");
            assertThat(c.identity().toCompletableFuture().join().orderNumber()).isEqualTo("6ES7 512-1CK01-0AB0");
            refused(c, "Tank.setpoint", S7Value.int16(1)); // The file allows no client.
        }
    }

    @Test
    void aClientWritesOnlyTheWritableVariables() throws Exception {
        try (Serve s = started(writable(""), false); S7PlusClient c = client(s)) {
            assertThat(s.writes()).isTrue();
            write(c, "Tank.setpoint", S7Value.int16(8));
            write(c, "Tank.counts", S7Value.of(S7Type.INT, 1, 2, 3));
            write(c, "\"Line 1\".recipe.name", S7Value.of(S7Type.STRING, "oil"));
            write(c, "Start", S7Value.bool(true));
            eventually(() -> writes.size() == 6);
            assertThat(writes.get(0)).containsEntry("name", "setpoint").containsEntry("variable", "Tank.setpoint")
                    .containsEntry("value", 8L).containsEntry("client", "127.0.0.1");
            assertThat(writes.get(2)).containsEntry("name", "counts").containsEntry("variable", "Tank.counts[1]");
            assertThat(audit).hasSize(6);
            assertThat(audit.get(4)).containsEntry("names", List.of("recipe")).containsEntry("value", "oil");
            for (String name : List.of("Tank.closed", "Tank.levelOk", "Tank.level", "\"Line 1\".labels")) {
                refused(c, name, name.endsWith("Ok") ? S7Value.bool(true) : name.endsWith("level") ? S7Value.real(1)
                        : name.endsWith("labels") ? S7Value.of(S7Type.STRING, "x", "y") : S7Value.int16(1));
            }
            assertThat(audit).hasSize(6);
            assertThat(notes).contains("refused the write of Tank.closed from 127.0.0.1: it is not a value with writable");
            auditFails = true;
            refused(c, "Tank.setpoint", S7Value.int16(9));
            assertThat(read(c, "Tank.setpoint").asLong()).isEqualTo(8);
            assertThat(read(c, "Tank.closed").asLong()).isZero();
            assertThat(s.metrics()).contains("{result=\"accepted\"} 6", "{result=\"refused\"} 6");
        }
        auditFails = false;
        try (Serve s = started(writable("").replace("127.0.0.0/8", "192.0.2.1"), false); S7PlusClient c = client(s)) {
            refused(c, "Tank.setpoint", S7Value.int16(1));
            assertThat(notes).anyMatch(n -> n.contains("writes.allowFrom does not list the client"));
        }
        try (Serve s = started(writable(""), true); S7PlusClient c = client(s)) {
            assertThat(s.writes()).isFalse();
            refused(c, "Tank.setpoint", S7Value.int16(1));
        }
    }

    @Test
    void theValuesAndTheCertificateStayForTheNextStart() throws Exception {
        String text = writable("\"stateDir\": \"kept\", ");
        String pin;
        try (Serve s = started(text, false); S7PlusClient c = client(s)) {
            pin = pin(s);
            write(c, "Tank.counts", S7Value.of(S7Type.INT, 1, 2, 3));
        }
        Path kept = dir.resolve("kept").resolve("certificate.json");
        if (Files.getFileStore(kept).supportsFileAttributeView("posix")) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(kept))).isEqualTo("rw-------");
        }
        certificate = new KeptCertificate(); // As another run of the command.
        try (Serve s = started(text, false); S7PlusClient c = client(s)) {
            assertThat(pin(s)).isEqualTo(pin);
            assertThat(read(c, "Tank.counts").elements()).containsExactly(1L, 2L, 3L);
        }
        // The same run without a state directory: a new configuration does not change the certificate.
        try (Serve s = started(writable(""), false)) {
            assertThat(pin(s)).isEqualTo(pin);
        }
        for (String damaged : List.of("x", "{\"schema\": \"s7comm-cli/serve-certificate/1\", \"password\": \"a\", \"store\": \"AAAA\"}",
                "{\"schema\": \"s7comm-cli/serve-certificate/1\", \"password\": \"a\", \"store\": \"!\"}")) {
            Files.writeString(kept, damaged);
            certificate = new KeptCertificate();
            assertThatThrownBy(() -> started(text, false)).as(damaged).isInstanceOf(CliException.class)
                    .hasMessageContaining("delete it to make a new certificate");
        }
    }

    @Test
    void aPasswordAndTheWeakestSecurity() throws Exception {
        password = Optional.of("secret");
        try (Serve s = started(head("", "") + VALUES, false); S7PlusClient c = client(s)) {
            assertThat(read(c, "Tank.setpoint").asLong()).isEqualTo(7);
            password = Optional.empty();
            try (S7PlusClient without = client(s)) {
                assertThatThrownBy(() -> read(without, "Tank.setpoint")).isInstanceOf(CompletionException.class);
            }
        }
        try (Serve s = started(head(", \"weakestSecurity\": \"session-key\"", "") + VALUES, false)) {
            assertThat(s.notes()).hasSize(2).anyMatch(n -> n.startsWith("public key "));
        }
        assertThat(ServeConfig.load(file(head(", \"weakestSecurity\": \"none\"", "") + VALUES)).weakest())
                .isEqualTo(SessionSecurity.NONE);
        password = Optional.of("secret");
        assertThatThrownBy(() -> started(head("", "\"identity\": {\"orderNumber\": \"none\"}, ") + VALUES, false))
                .isInstanceOf(CliException.class);
    }

    @Test
    void aMistakeStopsTheCommand() throws Exception {
        String v = "\"name\": \"a\", \"variable\": \"Tank.a\", ";
        Map<String, String> wrong = new LinkedHashMap<>();
        wrong.put("{\"name\": \"a\", \"variable\": \"Tank.a\"}", "type is missing");
        wrong.put("{\"name\": \"a\", \"type\": \"INT\"}", "an address, or a variable and its type");
        wrong.put("{" + v + "\"type\": \"INT\", \"address\": \"MW0:INT\"}", "an address, or a variable and its type");
        wrong.put("{\"name\": \"a\", \"variable\": \"Tank.a[1]\", \"type\": \"INT\"}", "An array is one value, without an index");
        wrong.put("{" + v + "\"type\": \"int\"}", "not a type: int");
        wrong.put("{" + v + "\"type\": \"FLOAT\"}", "not a type: FLOAT");
        wrong.put("{" + v + "\"type\": \"INT[0]\"}", "an array needs one element or more");
        wrong.put("{" + v + "\"type\": \"INT[2][3]\"}", "only a text has a length");
        wrong.put("{" + v + "\"type\": \"INT\", \"statusBit\": \"a..b\"}", "not the name of a variable");
        wrong.put("{" + v + "\"type\": \"STRING\", \"source\": {\"generator\": \"sine\"}}", "needs a number");
        wrong.put("{" + v + "\"type\": \"INT\"}, {\"name\": \"b\", \"address\": \"MW0:INT\"}", "one port serves one protocol");
        wrong.put("{" + v + "\"type\": \"INT\"}, {\"name\": \"b\", \"variable\": \"\\\"Tank\\\".a\", \"type\": \"INT\"}",
                "is there two times");
        wrong.put("{" + v + "\"type\": \"INT\"}, {\"name\": \"b\", \"variable\": \"Tank.a.b\", \"type\": \"INT\"}",
                "is there two times");
        wrong.put("{" + v + "\"type\": \"INT\", \"source\": {\"fixed\": \"x\"}}", "does not go with Tank.a:INT");
        for (Map.Entry<String, String> e : wrong.entrySet()) {
            assertThatThrownBy(() -> serve(head("", "") + "\"values\": [" + e.getKey() + "]}", false).close()).as(e.getKey())
                    .isInstanceOf(CliException.class).hasMessageContaining(e.getValue());
        }
        for (String type : List.of("STRING[0]", "STRING[99999]", "TIMER", "COUNTER")) {
            assertThatThrownBy(() -> serve(head("", "") + "\"values\": [{" + v + "\"type\": \"" + type + "\"}]}", false).close())
                    .as(type).isInstanceOf(CliException.class);
        }
        for (String text : List.of(head(", \"weakestSecurity\": \"weak\"", "") + VALUES,
                head("", "\"dataBlocks\": {\"1\": 9}, ") + VALUES, head(", \"weakestSecurity\": \"none\"", "")
                        + "\"values\": [{\"name\": \"a\", \"address\": \"MW0:INT\"}]}")) {
            Path f = file(text);
            assertThatThrownBy(() -> ServeConfig.load(f)).as(text).isInstanceOf(CliException.class);
        }
    }

    @Test
    void theCommandSaysTheCertificate() throws Exception {
        try (TestCpu cpu = new TestCpu(dir.resolve("cpu"))) {
            Files.writeString(dir.resolve("level.txt"), "1");
            String f = file(head("", "") + VALUES).toString();
            assertThat(cpu.run("serve", f, "--check").code()).isZero();
            TestCpu.Run r = cpu.run("serve", f, "--for", "300ms");
            assertThat(r.code()).as(r.err()).isZero();
            assertThat(r.err()).contains("serving 7 value(s)").containsPattern("certificate [0-9a-f]{64}");
        }
    }
}
