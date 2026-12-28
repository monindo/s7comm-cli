package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.CpuState;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.kb.MiniJson;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.S7Memory;
import com.monindo.protocol.s7comm.server.S7Server;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The commands against a real server on the loopback interface. */
@Timeout(60)
class CommandsTest {

    @TempDir
    private Path dirs;
    private final S7Memory memory = S7Memory.builder().dataBlock(1, 256).dataBlock(2, 64).area(S7Area.MARKERS, 16)
            .timers(4).build();
    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();
    private final List<String> questions = new ArrayList<>();
    private Optional<Boolean> answer = Optional.empty();
    private boolean terminal;
    private S7Server server;

    @BeforeEach
    void start() throws Exception {
        server = S7Server.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).memory(memory)
                .policy(AccessPolicy.builder().allowDataBlock(1).allowClock().allowControl().build()).build();
        server.start();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private int run(String... args) {
        out.getBuffer().setLength(0);
        err.getBuffer().setLength(0);
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(err, true);
        return Main.run(Console.of(o, e, terminal, q -> {
            questions.add(q);
            return answer;
        }, java.io.InputStream::nullInputStream, TestCpu.env(dirs)), o, e, args);
    }

    /** A command to the server: the command, then the host, the port and the other arguments. */
    private int cpu(String command, String... more) {
        List<String> args = new ArrayList<>(List.of(command, "127.0.0.1", "--port",
                Integer.toString(server.address().getPort())));
        args.addAll(List.of(more));
        return run(args.toArray(String[]::new));
    }

    private Map<String, Object> json() {
        return MiniJson.object(MiniJson.parse(out.toString()));
    }

    @Test
    void read() {
        memory.set("DB1.DBD4:REAL", com.monindo.protocol.s7comm.S7Value.real(0.1f));
        assertThat(cpu("read", "DB1.DBD4:REAL", "M0.0", "DB1.DBW0:INT[2]", "T1")).isZero();
        assertThat(json()).containsEntry("schema", "s7comm-cli/read/1");
        assertThat(out.toString()).contains("\"value\": 0.1").contains("\"value\": false").contains("PT0S");
        assertThat(cpu("read", "DB1.DBB0", "DB9.DBB0")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(out.toString()).contains("\"error\"").contains("\"hints\"").contains("BLOCK_MISSING");
        assertThat(cpu("read", "DB9.DBB0")).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(cpu("read", "nothing")).isEqualTo(ExitCode.USAGE.code());
        terminal = true;
        assertThat(cpu("read", "DB1.DBW0:INT[2]")).isZero();
        assertThat(out.toString()).startsWith("ADDRESS").contains("0 0");
    }

    @Test
    void writeAsksFirst() {
        assertThat(cpu("write", "DB1.DBW0:INT", "5")).isEqualTo(ExitCode.REFUSED.code());
        answer = Optional.of(false);
        assertThat(cpu("write", "DB1.DBW0:INT", "5")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(cpu("write", "DB1.DBW0:INT", "5", "--dry-run")).isZero();
        assertThat(cpu("write", "DB1.DBW0:INT", "5", "--yes", "--read-only")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isZero();
        assertThat(questions).hasSize(2).allMatch(q -> q.contains("DB1.DBW0") && q.contains("value 5")
                && q.contains("127.0.0.1"));
        answer = Optional.of(true);
        assertThat(cpu("write", "DB1.DBW0:INT", "5")).isZero();
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(5);
        assertThat(cpu("write", "--yes", "--", "DB1.DBW0:INT", "-7")).isZero();
        assertThat(json()).containsEntry("schema", "s7comm-cli/write/1");
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(-7);
        assertThat(cpu("write", "DB2.DBW0:INT", "5", "--yes")).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(cpu("write", "DB1.DBW0:INT[2]", "5", "--yes")).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu("write", "DB1.DBW0:INT", "x", "--yes")).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu("write", "DB1.DBW0:INT", "70000", "--yes")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void valuesOfEachKindGoThereAndBack() {
        for (String[] c : new String[][] {{"DB1.DBX0.1", "true"}, {"DB1.DBD0:REAL", "-2.5"}, {"DB1.DBB0:LREAL", "1.0E10"},
            {"DB1.DBB0:STRING[10]", "hello"}, {"DB1.DBD0:TIME", "PT0.25S", "250ms"}, {"DB1.DBB0:LTIME", "PT0.000005S",
                "5us"}, {"DB1.DBW0:DATE", "2026-12-23"}, {"DB1.DBD0:TOD", "10:11:12"},
            {"DB1.DBB0:DTL", "2026-12-23T10:11:12"}, {"DB1.DBB0:ULINT", "18446744073709551615"},
            {"DB1.DBB0:LWORD", "255", "0xff"}, {"DB1.DBW0", "255", "0xff"}, {"DB1.DBX0.1", "false", "off"},
            {"DB1.DBD0:TIME", "PT2M", "2m"}, {"DB1.DBD0:TIME", "PT1H", "1h"}, {"DB1.DBB0:LTIME", "PT0.000000009S",
                "9ns"}}) {
            if (c[0].contains("STRING")) {
                memory.set(c[0], S7Value.string("")); // As the program of a CPU declares it.
            }
            assertThat(cpu("write", "--yes", "--", c[0], c[c.length - 1])).as(c[0] + err).isZero();
            assertThat(json().get("after").toString()).as(c[0]).isEqualTo(c[1]);
            assertThat(json()).containsEntry("verified", true);
        }
        memory.set("DB1.DBB0:STRING[10]", S7Value.string("old"));
        assertThat(cpu("write", "--yes", "--", "DB1.DBB0:STRING[20]", "new")).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(err.toString()).contains("nothing was written", "length of 20", "one of 10");
        assertThat(memory.get("DB1.DBB0:STRING[10]").asText()).isEqualTo("old");
        assertThat(cpu("write", "--yes", "--", "DB1.DBD0:REAL", "NaN")).isZero();
        assertThat(cpu("write", "--yes", "--", "DB1.DBD0:TIME", "5")).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu("write", "--yes", "--", "DB1.DBB0:LTIME", "999999999999999999h")).isEqualTo(2);
        assertThat(cpu("write", "--yes", "--", "DB1.DBX0.0", "maybe")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void aWriteRepairsOctetsThatAreNoValue() {
        memory.set("DB1.DBD0:DWORD", com.monindo.protocol.s7comm.S7Value.of(com.monindo.protocol.s7comm.S7Type.DWORD,
                0xFFFFFFFFL));
        assertThat(cpu("write", "DB1.DBD0:TOD", "10:11:12", "--yes")).isZero();
        assertThat(json()).containsEntry("before", null).containsEntry("after", "10:11:12");
        assertThat(cpu("write", "DB9.DBD0:TOD", "10:11:12", "--yes")).isEqualTo(ExitCode.DEVICE_ERROR.code());
    }

    @Test
    void infoSlotsBlocksAndClock() {
        assertThat(cpu("info")).isZero();
        assertThat(json()).containsEntry("moduleName", "s7comm-server").containsEntry("state", "RUN");
        assertThat(cpu("slots", "--max-slot", "1")).isZero();
        assertThat(out.toString()).contains("\"accepted\": true").contains("\"pduLength\": 480");
        assertThat(cpu("blocks")).isZero();
        assertThat(out.toString()).contains("\"number\": 2");
        assertThat(cpu("blocks", "--block-type", "fc")).isZero();
        assertThat(cpu("clock")).isZero();
        assertThat(cpu("clock", "--set", "2030-01-02T03:04:05")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(cpu("clock", "--set", "2030-01-02T03:04:05", "--dry-run")).isZero();
        assertThat(cpu("clock", "--set", "2030-01-02T03:04:05", "--yes")).isZero();
        assertThat((String) json().get("clock")).startsWith("2030-01-02T03:04:0");
        assertThat(cpu("clock", "--set", "now", "--yes")).isZero();
        assertThat(cpu("clock", "--set", "soon")).isEqualTo(ExitCode.USAGE.code());
    }

    /** A CPU whose protection list is too short, and that has no data block: the rest is in the output. */
    @Test
    void refusalsAreInTheOutput() throws Exception {
        try (S7Server small = S7Server.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
                .memory(S7Memory.builder().area(S7Area.MARKERS, 1).build())
                .statusList(new com.monindo.protocol.s7comm.SystemStatusList(0x0232, 4,
                        List.of(com.monindo.protocol.s7comm.S7Data.ofHex("0004")))).build()) {
            small.start();
            String port = Integer.toString(small.address().getPort());
            assertThat(run("info", "127.0.0.1", "--port", port)).isEqualTo(ExitCode.PARTIAL.code());
            assertThat(out.toString()).contains("\"errors\"", "\"state\": \"RUN\"");
            assertThat(run("blocks", "127.0.0.1", "--port", port, "--block-type", "db")).isZero();
            assertThat(json().get("blocks")).isEqualTo(List.of());
        }
    }

    @Test
    void eachChangeIsInTheAuditFile(@TempDir Path dir) throws Exception {
        String audit = dir.resolve("audit.jsonl").toString();
        assertThat(cpu("write", "DB1.DBB0", "3", "--yes", "--audit-file", audit)).isZero();
        assertThat(cpu("write", "DB2.DBB0", "3", "--yes", "--audit-file", audit)).isEqualTo(4);
        assertThat(cpu("write", "DB1.DBB0", "4", "--audit-file", audit)).isEqualTo(ExitCode.REFUSED.code());
        assertThat(cpu("write", "DB1.DBB0", "4", "--dry-run", "--audit-file", audit)).isZero();
        List<String> lines = Files.readAllLines(Path.of(audit));
        assertThat(lines).hasSize(4);
        assertThat(lines.get(1)).contains("write DB1.DBB0", "value 3", "\"done\"");
        assertThat(lines.get(3)).contains("DB2.DBB0", "failed:");
        assertThat(cpu("write", "DB1.DBB0", "5", "--yes", "--audit-file", dir.toString()))
                .isEqualTo(ExitCode.INTERNAL.code());
        assertThat(memory.get("DB1.DBB0").asLong()).isEqualTo(3);
    }

    @Test
    void completionIsAScript() {
        assertThat(run("completion")).isZero();
        assertThat(out.toString()).contains("complete ", "--dry-run");
    }

    @Test
    void cpuControlAsksFirst() {
        assertThat(cpu("cpu", "stop")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(cpu("cpu", "stop", "--dry-run")).isZero();
        assertThat(server.state()).isEqualTo(CpuState.RUN);
        assertThat(cpu("cpu", "stop", "--yes")).isZero();
        assertThat(server.state()).isEqualTo(CpuState.STOP);
        assertThat(cpu("cpu", "warm", "--yes")).isZero();
        assertThat(server.state()).isEqualTo(CpuState.RUN);
        assertThat(cpu("cpu", "cold", "--yes")).isZero();
        assertThat(cpu("cpu", "jump")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void upload(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("db1");
        // The server has no upload.
        assertThat(cpu("upload", "DB1", file.toString())).isEqualTo(ExitCode.DEVICE_ERROR.code());
        assertThat(file).doesNotExist();
        assertThat(cpu("upload", "XY1", file.toString())).isEqualTo(ExitCode.USAGE.code());
        Files.writeString(file, "mine");
        assertThat(cpu("upload", "DB1", file.toString())).isEqualTo(ExitCode.USAGE.code());
        assertThat(file).hasContent("mine");
    }

    @Test
    void watch() throws Exception {
        CompletableFuture<Void> change = CompletableFuture.runAsync(() -> memory.set("DB1.DBB0",
                com.monindo.protocol.s7comm.S7Value.of(com.monindo.protocol.s7comm.S7Type.BYTE, 9)),
                CompletableFuture.delayedExecutor(300, java.util.concurrent.TimeUnit.MILLISECONDS));
        assertThat(cpu("watch", "DB1.DBB0", "--interval", "50ms", "--count", "2")).isZero();
        change.join();
        List<String> lines = out.toString().lines().toList();
        assertThat(lines).hasSize(2);
        assertThat(MiniJson.object(MiniJson.parse(lines.get(1))).get("value").toString()).isEqualTo("9");
        terminal = true;
        assertThat(cpu("watch", "DB9.DBB0", "--for", "200ms")).isZero();
        assertThat(out.toString()).contains("error:");
        assertThat(cpu("watch", "DB1.DBB0", "--interval", "0s")).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu("watch", "DB1.DBB0", "--for", "x")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void connectionsThatFail() {
        server.close();
        assertThat(cpu("read", "DB1.DBB0", "--timeout", "500ms")).isEqualTo(ExitCode.NO_ANSWER.code());
        assertThat(cpu("slots", "--max-slot", "0", "--timeout", "500ms")).isEqualTo(ExitCode.NO_ANSWER.code());
        assertThat(cpu("read", "DB1.DBB0", "--timeout", "5")).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu("read", "DB1.DBB0", "--timeout", "1h")).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu("read", "DB1.DBB0", "--tsaps", "1")).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu("read", "DB1.DBB0", "--slot", "99")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void sim() {
        assertThat(run("sim", "--port", "0", "--for", "100ms", "--db", "5=16", "--set", "DB5.DBW0:INT[2]=1 2", "--set",
                "M0.0=true", "--allow-writes", "--allow-control")).isZero();
        assertThat(err.toString()).contains("serving on /127.0.0.1:");
        assertThat(run("sim", "--port", Integer.toString(server.address().getPort()), "--for", "100ms"))
                .isEqualTo(ExitCode.INTERNAL.code());
        assertThat(run("sim", "--port", "0", "--set", "DB1.DBB0")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("sim", "--port", "0", "--set", "DB7.DBB0=1")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("sim", "--port", "70000")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("sim", "--bind", "not a host", "--for", "1ms")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void simServesTheClient() throws Exception {
        CompletableFuture<Integer> sim = new CompletableFuture<>();
        StringWriter notes = new StringWriter();
        int port;
        try (java.net.ServerSocket free = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = free.getLocalPort();
        }
        PrintWriter all = new PrintWriter(notes, true);
        Thread t = Thread.ofVirtual().start(() -> sim.complete(Main.run(Console.of(all, all, false,
                q -> Optional.empty(), java.io.InputStream::nullInputStream, TestCpu.env(dirs)), all, all, "sim", "--port", Integer.toString(port),
                "--for", "3s", "--allow-writes")));
        for (int i = 0; i < 200 && !notes.toString().contains("serving"); i++) {
            Thread.sleep(10);
        }
        assertThat(run("write", "127.0.0.1", "--port", Integer.toString(port), "--yes", "DB1.DBB0", "7")).isZero();
        assertThat(sim.join()).isZero();
        t.join();
        assertThat(notes.toString()).contains("wrote DB1.DBB0").contains("CONNECTION_OPENED");
    }

    @Test
    void usageAndHelp() {
        assertThat(run()).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("--version")).isZero();
        assertThat(out.toString()).startsWith("s7 0.");
        assertThat(run("--help")).isZero();
        assertThat(out.toString()).contains("slots", "probe", "read", "write", "sim", "Exit codes");
        assertThat(run("nothing")).isEqualTo(ExitCode.USAGE.code());
        assertThat(run("read", "h", "@file")).isEqualTo(ExitCode.USAGE.code());
        for (ExitCode c : ExitCode.values()) {
            assertThat(c.meaning()).isNotBlank();
        }
        assertThat(ExitCode.of(new IllegalStateException())).isEqualTo(ExitCode.INTERNAL);
        assertThat(ExitCode.of(new com.monindo.protocol.s7comm.OverloadException("x"))).isEqualTo(ExitCode.INTERNAL);
    }
}
