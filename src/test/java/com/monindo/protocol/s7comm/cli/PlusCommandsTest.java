package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.CpuState;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import com.monindo.protocol.s7comm.wire.PlusWire;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** {@code s7 plus} against a real server on the loopback interface. */
@Timeout(60)
class PlusCommandsTest {

    @TempDir
    private Path dirs;
    private final Map<String, String> env = new HashMap<>();
    private final SymbolMemory memory = SymbolMemory.builder()
            .dataBlock(1, "Tank", b -> b.variable("level", S7Type.REAL).array("counts", S7Type.INT, 1, 3)
                    .text("name", S7Type.STRING, 8))
            .dataBlock(2, "Line 1", b -> b.variable("speed", S7Type.INT))
            .tags(S7Area.MARKERS, b -> b.variable("Start", S7Type.BOOL)).build();
    private S7PlusServer server;
    private boolean terminal;
    private volatile StringWriter out;
    private volatile StringWriter err;

    @BeforeEach
    void start() throws Exception {
        env.putAll(TestCpu.env(dirs));
        serve(S7PlusServer.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0)));
        memory.set("Tank.level", S7Value.real(0.1f));
    }

    private void serve(S7PlusServer.Builder b) throws Exception {
        stop();
        server = b.memory(memory).policy(AccessPolicy.builder().allowDataBlock(1).allowControl().build()).build();
        server.start();
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    private int run(String... args) {
        out = new StringWriter();
        err = new StringWriter();
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(err, true);
        return Main.run(Console.of(o, e, terminal, q -> Optional.empty(), java.io.InputStream::nullInputStream, env), o, e,
                args);
    }

    private int plus(String command, String... more) {
        List<String> args = new ArrayList<>(List.of("plus", command, "127.0.0.1", "--port",
                Integer.toString(server.address().getPort()), "--certificate", server.certificateSha256()));
        args.addAll(List.of(more));
        return run(args.toArray(String[]::new));
    }

    @Test
    void theCertificateComesFirst() throws Exception {
        String port = Integer.toString(server.address().getPort());
        assertThat(run("plus", "info", "127.0.0.1", "--port", port)).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(err.toString()).contains(server.certificateSha256()).contains("--certificate");
        assertThat(plus("info", "--ca", "x")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("plus", "info", "127.0.0.1", "--port", port, "--ca", dirs.resolve("none").toString()))
                .isEqualTo(ExitCode.USAGE.code());
        serve(S7PlusServer.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
                .certificate(PlusWire.keys(), PlusWire.keyPassword()));
        Path ca = Files.writeString(dirs.resolve("ca.pem"), "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder()
                .encodeToString(PlusWire.keys().getCertificate("cpu").getEncoded()) + "\n-----END CERTIFICATE-----\n");
        assertThat(run("plus", "read", "127.0.0.1", "--port", Integer.toString(server.address().getPort()), "--ca",
                ca.toString(), "Tank.level")).as(err.toString()).isZero();
    }

    @Test
    void infoAndSymbols() {
        assertThat(plus("info")).as(err.toString()).isZero();
        assertThat(out.toString()).contains("s7comm-cli/plus-info/1").contains("\"state\": \"RUN\"").contains("TLSv1.3");
        assertThat(plus("symbols")).isZero();
        assertThat(out.toString()).contains("Array[1..3] of INT").contains("Start").contains("STRING[8]");
        terminal = true;
        assertThat(plus("symbols", "--blocks")).isZero();
        assertThat(out.toString()).startsWith("NUMBER").contains("Line 1");
        assertThat(plus("symbols", "Tank")).isZero();
        assertThat(out.toString()).doesNotContain("Start");
        assertThat(plus("symbols", "Pump")).isEqualTo(ExitCode.USAGE.code());
        assertThat(plus("info")).isZero();
        assertThat(out.toString()).startsWith("PROPERTY");
        assertThat(run("plus")).isEqualTo(ExitCode.USAGE.code());
        assertThat(err.toString()).contains("symbols");
    }

    @Test
    void certificateAndBrowse() {
        assertThat(run("plus", "certificate", "127.0.0.1", "--port", Integer.toString(server.address().getPort()))).isZero();
        assertThat(out.toString()).contains("s7comm-cli/plus-certificate/1").contains(server.certificateSha256())
                .contains("notAfter");
        assertThat(plus("browse")).isZero();
        assertThat(out.toString()).contains("\"kind\": \"data block\"").contains("Start").doesNotContain("Tank.level");
        assertThat(plus("browse", "Tank")).isZero();
        assertThat(out.toString()).contains("Tank.level").contains("Array[1..3] of INT");
        assertThat(plus("browse", "Tank.level")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void readAndWrite() throws Exception {
        assertThat(plus("read", "Tank.level", "\"Line 1\".speed", "Tank.counts")).isZero();
        assertThat(out.toString()).contains("\"value\": 0.1").contains("s7comm-cli/plus-read/1");
        assertThat(plus("read", "Tank.none")).isEqualTo(ExitCode.USAGE.code());
        assertThat(plus("read", "Tank.level", "Tank.none")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(out.toString()).contains("\"value\": 0.1").contains("Tank.none");
        assertThat(plus("write", "Tank.level", "2.5")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(plus("write", "Tank.level", "2.5", "--yes", "--read-only")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(plus("write", "Tank.level", "2.5", "--dry-run")).isZero();
        assertThat(memory.get("Tank.level").asDouble()).isEqualTo(0.1f);
        assertThat(plus("write", "Tank.level", "2.5", "--yes")).isZero();
        assertThat(out.toString()).contains("\"after\": 2.5");
        // The CPU cannot check the address of an array.
        assertThat(plus("write", "Tank.counts", "1", "2", "3", "--yes")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(err.toString()).contains("--unchecked-program");
        assertThat(memory.get("Tank.counts").elements()).containsExactly(0L, 0L, 0L);
        assertThat(plus("write", "Tank.counts", "1", "2", "3", "--yes", "--unchecked-program")).isZero();
        assertThat(memory.get("Tank.counts").elements()).containsExactly(1L, 2L, 3L);
        assertThat(plus("write", "Tank.counts", "1", "--yes")).isEqualTo(ExitCode.USAGE.code());
        assertThat(plus("write", "\"Line 1\".speed", "1", "--yes")).isEqualTo(ExitCode.DEVICE_ERROR.code());
        String audit = Files.readString(dirs.resolve("state").resolve("audit.jsonl"));
        assertThat(audit).contains("\"plus write\"").contains("\"protocol\":\"s7comm-plus\"").contains("failed: ");
        assertThat(run("undo", "--yes")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(err.toString()).contains("--unchecked-program");
        assertThat(run("undo", "--yes", "--unchecked-program")).as(err.toString()).isZero();
        assertThat(out.toString()).contains("\"variable\": \"Tank.counts\"");
        assertThat(memory.get("Tank.counts").elements()).containsExactly(0L, 0L, 0L);
        assertThat(run("undo", "--yes")).isZero();
        assertThat(err.toString()).contains("already");
        memory.set("Tank.counts", S7Value.of(S7Type.INT, List.of(1L, 2L, 4L)));
        assertThat(run("undo", "--yes")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(err.toString()).contains("not the value of the write");
        // Another program: the name is there, with another type.
        int port = server.address().getPort();
        serve(S7PlusServer.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), port))
                .certificate(PlusWire.keys(), PlusWire.keyPassword()));
        assertThat(run("undo", "--yes")).as("another certificate").isEqualTo(ExitCode.DEVICE_ERROR.code());
    }

    @Test
    void aCpuWithoutTls() throws Exception {
        serve(S7PlusServer.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
                .weakestSecurity(SessionSecurity.SESSION_KEY).offerTls(false)
                .identity(new CpuIdentity("6ES7 512-1CK01-0AB0", "2.6.0", "", "", "", "", "")).password("secret".toCharArray()));
        String[] cpu = {"127.0.0.1", "--port", Integer.toString(server.address().getPort())};
        env.put("S7_PASSWORD", "secret");
        assertThat(run(join("info", cpu))).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(err.toString()).contains("--weakest-security accepts");
        assertThat(run(join("info", cpu, "--weakest-security", "session-key"))).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(err.toString()).contains("give the key with --public-key");
        assertThat(run(join("info", cpu, "--weakest-security", "low"))).isEqualTo(ExitCode.USAGE.code());
        String[] key = {"127.0.0.1", "--port", cpu[2], "--weakest-security", "session-key", "--public-key",
            server.cpuPublicKey()};
        assertThat(run(join("info", key))).as(err.toString()).isZero();
        assertThat(out.toString()).contains("\"security\": \"session-key\"");
        assertThat(run(join("write", key, "Tank.level", "3.5", "--yes"))).isZero();
        assertThat(run("undo", "--yes")).as(err.toString()).isZero();
        assertThat(memory.get("Tank.level").asDouble()).isEqualTo(0.1f);
        assertThat(run("plus", "sim", "--no-tls")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("plus", "sim", "--weakest-security", "x")).isEqualTo(ExitCode.USAGE.code());
        env.remove("S7_PASSWORD");
        assertThat(run("plus", "sim", "--port", "0", "--weakest-security", "session-key", "--no-tls", "--for", "50ms")).isZero();
        assertThat(err.toString()).contains("public key 00:");
    }

    @Test
    void snapshotsOfVariables() throws Exception {
        Path before = dirs.resolve("before.json");
        assertThat(plus("snapshot")).isEqualTo(ExitCode.USAGE.code());
        assertThat(plus("snapshot", "--all", "--file", before.toString())).as(err.toString()).isZero();
        assertThat(plus("snapshot", "--all", "--file", before.toString())).isEqualTo(ExitCode.USAGE.code());
        assertThat(Files.readString(before)).contains("Tank.counts").contains("Line 1").contains("Start");
        assertThat(plus("diff", before.toString())).isZero();
        assertThat(out.toString()).contains("\"changes\": []");
        memory.set("Tank.counts", S7Value.of(S7Type.INT, List.of(0L, 9L, 0L)));
        terminal = true;
        assertThat(plus("diff", before.toString())).isZero();
        assertThat(out.toString()).contains("Tank.counts #1").contains("9");
        terminal = false;
        Path after = dirs.resolve("after.json");
        assertThat(plus("snapshot", "\"Tank\".counts", "Tank.none", "--file", after.toString())).isEqualTo(
                ExitCode.PARTIAL.code());
        assertThat(run("diff", before.toString(), after.toString())).isZero();
        assertThat(out.toString()).contains("removed").contains("Tank.counts #1");
        assertThat(run("diff", before.toString(), "127.0.0.1", "--live")).isEqualTo(ExitCode.USAGE.code());
        assertThat(err.toString()).contains("s7 plus diff");
        assertThat(run("sim", "--port", "0", "--from", before.toString())).isEqualTo(ExitCode.USAGE.code());
        for (String wrong : List.of("{}", "{\"variable\":\"a\"}", "{\"variable\":\"a\",\"type\":\"INT\",\"count\":2,"
                + "\"value\":1}", "{\"variable\":\"a\",\"type\":\"THING\",\"count\":1,\"value\":1}")) {
            Files.writeString(after, "{\"schema\":\"s7comm-cli/snapshot/1\",\"values\":[" + wrong + "]}");
            assertThat(plus("diff", after.toString())).as(wrong).isEqualTo(ExitCode.USAGE.code());
        }
        Files.writeString(after, "{\"schema\":\"s7comm-cli/snapshot/1\",\"values\":[{\"address\":\"MW0\",\"value\":1}]}");
        assertThat(plus("diff", after.toString())).isEqualTo(ExitCode.USAGE.code());
        assertThat(err.toString()).contains("s7 diff --live");
    }

    @Test
    void watchAndControl() {
        assertThat(plus("watch", "Tank.level", "Start", "--count", "2", "--interval", "100ms")).isZero();
        assertThat(out.toString().lines()).hasSize(2);
        terminal = true;
        assertThat(plus("watch", "Tank.level", "--count", "2", "--interval", "100ms", "--for", "300ms")).isZero();
        assertThat(out.toString()).contains("Tank.level  0.1");
        assertThat(err.toString()).contains("the time is over");
        assertThat(plus("cpu", "stop", "--yes")).isZero();
        assertThat(server.state()).isEqualTo(CpuState.STOP);
        assertThat(plus("cpu", "start", "--dry-run")).isZero();
        assertThat(server.state()).isEqualTo(CpuState.STOP);
        assertThat(plus("cpu", "start", "--yes")).isZero();
        assertThat(server.state()).isEqualTo(CpuState.RUN);
        assertThat(plus("cpu", "reboot", "--yes")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void theProfileHasTheCertificate() throws Exception {
        Path file = dirs.resolve("lab.json");
        Files.writeString(file, "{\"schema\":\"s7comm-site/1\",\"cpus\":{\"press\":{\"host\":\"127.0.0.1\",\"port\":"
                + server.address().getPort() + ",\"certificate\":\"" + server.certificateSha256() + "\"}}}");
        assertThat(run("plus", "read", "press", "--site", file.toString(), "Tank.level")).as(err.toString()).isZero();
        Files.writeString(file, "{\"schema\":\"s7comm-site/1\",\"cpus\":{\"press\":{\"host\":\"x\",\"certificate\":\"12\"}}}");
        assertThat(run("plus", "read", "press", "--site", file.toString(), "a")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void aSimulatedCpuWithAPassword() throws Exception {
        env.put("S7_PASSWORD", "secret");
        CompletableFuture<Integer> sim = CompletableFuture.supplyAsync(() -> run("plus", "sim", "--port", "0", "--for", "8s",
                "--allow-writes", "--var", "Tank.level:REAL=12.5", "--var", "Tank.name:STRING[20]=water", "--var",
                "Tank.counts:INT[3]=1 2 3", "--var", "Start:BOOL"));
        Matcher m;
        Pattern ready = Pattern.compile(":(\\d+); Ctrl.*?certificate ([0-9a-f]{64})", Pattern.DOTALL);
        do {
            Thread.sleep(20);
            m = ready.matcher(err == null ? "" : err.toString());
        } while (!m.find() && !sim.isDone());
        String[] cpu = {"127.0.0.1", "--port", m.group(1), "--certificate", m.group(2)};
        assertThat(run(join("read", cpu, "Tank.level", "Tank.name", "Tank.counts", "Start"))).as(err.toString()).isZero();
        assertThat(out.toString()).contains("12.5").contains("water").contains("false");
        assertThat(run(join("write", cpu, "Start", "on", "--yes", "--unchecked-program"))).isZero();
        env.put("S7_PASSWORD", "wrong");
        assertThat(run(join("info", cpu))).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(err.toString()).doesNotContain("wrong\"").contains("password");
        env.remove("S7_PASSWORD");
        assertThat(run(join("info", cpu, "--user", "x"))).isEqualTo(ExitCode.USAGE.code());
        assertThat(run(join("read", cpu, "Tank.level"))).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(run("plus", "sim", "--port", "0", "--var", "x")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("plus", "sim", "--port", "0", "--var", "x:THING")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("plus", "sim", "--port", "70000")).isEqualTo(ExitCode.USAGE.code());
        assertThat(sim.join()).isZero();
    }

    private static String[] join(String command, String[] cpu, String... more) {
        List<String> l = new ArrayList<>(List.of("plus", command));
        l.addAll(List.of(cpu));
        l.addAll(List.of(more));
        return l.toArray(String[]::new);
    }
}
