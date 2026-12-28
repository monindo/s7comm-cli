package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.ReturnCode;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** What {@code probe-write} and {@code undo} do when an answer is late, a write is partial or the audit trail misses a line. */
@Timeout(90)
class ProbeFaultsTest extends ProbeFixture {

    private static final int STOP = 0x29;

    private int s7(String... args) {
        out = new StringWriter();
        PrintWriter o = new PrintWriter(out, true);
        return Main.run(Console.of(o, o, false, q -> Optional.empty(), InputStream::nullInputStream, env), o, o, args);
    }

    private Path audit() {
        return dirs.resolve("state").resolve("audit.jsonl");
    }

    private static void until(BooleanSupplier ok) throws InterruptedException {
        for (int i = 0; i < 300 && !ok.getAsBoolean(); i++) {
            TimeUnit.MILLISECONDS.sleep(50);
        }
    }

    /**
     * Forwards connections. A connection for S7comm-plus goes to its own server, and a request with a function number waits.
     */
    static ServerSocket proxy(int classic, int plus, int function, long delayMs) throws IOException {
        return proxy(classic, plus, function, delayMs, 0);
    }

    /** As above. After the request that waits, new connections close at once for a time. */
    static ServerSocket proxy(int classic, int plus, int function, long delayMs, long silenceMs) throws IOException {
        AtomicLong quiet = new AtomicLong(System.nanoTime());
        ServerSocket s = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(() -> {
            while (!s.isClosed()) {
                try {
                    Socket client = s.accept();
                    Thread.ofVirtual().start(() -> forward(client, classic, plus, function, delayMs, silenceMs, quiet));
                } catch (IOException e) {
                    return;
                }
            }
        });
        return s;
    }

    private static void forward(Socket client, int classic, int plus, int function, long delayMs, long silenceMs,
            AtomicLong quiet) {
        byte[] b = new byte[65_536];
        try {
            int n = client.getInputStream().read(b);
            if (System.nanoTime() - quiet.get() < 0) {
                client.close();
                return;
            }
            boolean named = new String(b, 0, Math.max(n, 0), StandardCharsets.ISO_8859_1).contains("SIMATIC");
            Socket server = new Socket(InetAddress.getLoopbackAddress(), named ? plus : classic);
            Thread.ofVirtual().start(() -> {
                try (client) {
                    server.getInputStream().transferTo(client.getOutputStream());
                } catch (IOException e) {
                    // The client is gone.
                }
            });
            for (; n > 0; n = client.getInputStream().read(b)) {
                if (n > 17 && b[7] == 0x32 && b[8] == 1 && b[17] == function) {
                    quiet.set(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(silenceMs));
                    TimeUnit.MILLISECONDS.sleep(delayMs);
                }
                server.getOutputStream().write(b, 0, n);
            }
            TimeUnit.SECONDS.sleep(1); // The server still reads what came last.
            server.close();
        } catch (IOException | InterruptedException e) {
            // One side is gone.
        }
    }

    /** The CPU takes the first text of an array and refuses the second one. The run puts it back, and undo must not move it again. */
    @Test
    void undoAfterAPartialWriteLeavesTheValueBefore() throws Exception {
        AtomicInteger n = new AtomicInteger();
        int port = classic(b -> b.writeHandler(e -> CompletableFuture.completedFuture(n.incrementAndGet() == 2
                ? ReturnCode.ACCESS_DENIED : ReturnCode.SUCCESS), Duration.ofSeconds(5)));
        memory.set("DB1.DBB20:STRING[8][2]", S7Value.of(S7Type.STRING, "pump", "fan"));
        run("probe-write", port, "--address", "DB1.DBB20:STRING[8][2]", "--yes");
        assertThat(memory.get("DB1.DBB20:STRING[8][2]").elements()).as(err.toString()).containsExactly("pump", "fan");
        assertThat(Files.readString(audit())).contains("\"unknown\":true");
        assertThat(s7("undo", "--yes")).as(out.toString()).isZero();
        assertThat(memory.get("DB1.DBB20:STRING[8][2]").elements()).containsExactly("pump", "fan");
        assertThat(out.toString()).contains("Nothing was sent");
    }

    /** The line of a result is missing: the way back is not a change to undo. */
    @Test
    void aMissingLineDoesNotTurnTheWayBackIntoAChange() throws Exception {
        int port = classic(b -> b);
        run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes");
        List<String> lines = new ArrayList<>(Files.readAllLines(audit()).subList(0, 4)); // Asked, done, the way back asked, done.
        lines.remove(1);
        Files.write(audit(), lines);
        int before = writes.get();
        assertThat(s7("undo", "--yes")).as(out.toString()).isZero();
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(7);
        assertThat(writes).hasValue(before);
    }

    /** The CPU stops after the client gave the answer up. */
    @Test
    void aLateStopIsFollowedByAStart() throws Exception {
        int port = classic(b -> b);
        timeout = "300ms";
        try (ServerSocket late = proxy(port, port, STOP, 2_000)) {
            assertThat(run("probe-write", late.getLocalPort(), "--slot", "2", "--stop", "--yes", "--confirm-stop"))
                    .as(err.toString()).isEqualTo(ExitCode.PARTIAL.code());
            TimeUnit.SECONDS.sleep(1);
            assertThat(classic.state().toString()).as(out.toString() + err).isEqualTo("RUN");
            assertThat(check("s7comm", "stop").toString()).contains("after=STOP", "end=RUN");
        }
    }

    /** The stop can come at any time: the end of the run says it, and nothing else disturbs the CPU. */
    @Test
    void aStopWithoutAnAnswerIsAnAlarm() throws Exception {
        int port = classic(b -> b);
        timeout = "300ms";
        try (ServerSocket late = proxy(port, port, STOP, 60_000)) {
            assertThat(run("probe-write", late.getLocalPort(), "--slot", "2", "--stop", "--warm-restart", "--yes",
                    "--confirm-stop", "--confirm-warm-restart")).isEqualTo(ExitCode.PARTIAL.code());
            assertThat(err.toString()).contains("THE STOP HAD NO ANSWER");
            assertThat(json().get("alarms").toString()).contains("It can stop later");
            assertThat(json().get("notRun").toString()).contains("the state of the CPU is not sure");
        }
    }

    /** The CPU takes the write during the last wait: the run still puts the value back. */
    @Test
    void aLateWriteGoesBack() throws Exception {
        int port = late(2_000);
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(memory.get("DB1.DBW0:INT").asLong()).as(err.toString()).isEqualTo(7);
        assertThat((List<?>) json().get("notRestored")).isEmpty();
        assertThat(json().get("notRun").toString()).contains("a write before had no answer");
    }

    /** The CPU takes the write after the end of the run: the user knows it, and undo takes it back. */
    @Test
    void aWriteAfterTheEndIsAnnounced() throws Exception {
        int port = late(9_000);
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(err.toString()).contains("CHECK AGAIN: DB1.DBW0:INT, value before 7", "s7 undo");
        assertThat(json().get("notRestored").toString()).contains("can still take the write");
        until(() -> memory.get("DB1.DBW0:INT").asLong() == 8);
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(8);
        assertThat(s7("undo", "--yes")).as(out.toString()).isZero();
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(7);
    }

    private int late(long ms) throws IOException {
        AtomicInteger n = new AtomicInteger();
        timeout = "300ms";
        return classic(b -> b.writeHandler(e -> n.incrementAndGet() > 1 ? CompletableFuture.completedFuture(ReturnCode.SUCCESS)
                : CompletableFuture.supplyAsync(() -> ReturnCode.SUCCESS, CompletableFuture.delayedExecutor(ms,
                        TimeUnit.MILLISECONDS)), Duration.ofSeconds(20)));
    }

    /** A killed run left the whole value of several messages, or a part of it. */
    @Test
    void undoTakesALongValueBack() throws Exception {
        int port = classic(b -> b);
        String address = "DB1.DBB100:BYTE[1000]";
        assertThat(run("probe-write", port, "--address", address, "--yes", "--split-writes")).as(err.toString()).isZero();
        List<String> lines = Files.readAllLines(audit());
        for (int moved : new int[] {10, 4}) {
            Files.write(audit(), lines.subList(0, 1));
            List<Object> test = new ArrayList<>(Collections.nCopies(1_000, 0L));
            Collections.fill(test.subList(0, moved), 1L);
            memory.set(address, S7Value.of(S7Type.BYTE, test));
            assertThat(s7("undo", "--yes")).as(out.toString()).isZero();
            assertThat(memory.get(address).elements()).as("%d moved", moved).containsOnly(0L);
        }
        Files.write(audit(), lines.subList(0, 1));
        memory.set("DB1.DBB100", S7Value.of(S7Type.BYTE, 9L)); // Neither the value before nor the one of the test.
        assertThat(s7("undo", "--yes")).isEqualTo(ExitCode.REFUSED.code());
    }

    /** A run that put everything back does not hide the write before it. */
    @Test
    void aCleanRunDoesNotHideAnEarlierWrite() throws Exception {
        int port = classic(b -> b);
        assertThat(s7("write", "127.0.0.1", "--port", Integer.toString(port), "DB1.DBW10:INT", "30", "--yes")).isZero();
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).as(err.toString()).isZero();
        assertThat(s7("undo", "--yes")).as(out.toString()).isZero();
        assertThat(memory.get("DB1.DBW10:INT").asLong()).isZero();
    }

    /** The way back would change the octets: the run leaves the value alone. */
    @Test
    void aValueWithAnotherFormIsNotWritten() throws Exception {
        int port = classic(b -> b);
        memory.set("DB1.DBB30:BYTE[2]", S7Value.of(S7Type.BYTE, 0x10L, 0x05L)); // 500 ms with the base of 100 ms.
        List<Object> dtl = List.of(0x07L, 0xEAL, 12L, 26L, 0L, 1L, 2L, 3L, 0L, 0L, 0L, 0L); // No day of the week.
        memory.set("DB1.DBB40:BYTE[12]", S7Value.of(S7Type.BYTE, dtl));
        assertThat(run("probe-write", port, "--address", "DB1.DBW30:S5TIME", "--address", "DB1.DBB40:DTL", "--yes"))
                .as(err.toString()).isZero();
        assertThat(writes).hasValue(0);
        assertThat(json().get("notRun").toString()).contains("write DB1.DBW30:S5TIME", "write DB1.DBB40:DTL", "a form of this");
        assertThat(memory.get("DB1.DBB30:BYTE[2]").elements()).containsExactly(0x10L, 0x05L);
        assertThat(memory.get("DB1.DBB40:BYTE[12]").elements()).isEqualTo(dtl);
    }

    /** The forms that a write gives go through, octet for octet. */
    @Test
    void aValueWithTheFormOfAWriteGoesBack() throws Exception {
        int port = classic(b -> b);
        memory.set("DB1.DBB30:BYTE[2]", S7Value.of(S7Type.BYTE, 0x00L, 0x50L));
        List<Object> dtl = List.of(0x07L, 0xEAL, 12L, 26L, 7L, 1L, 2L, 3L, 0L, 0L, 0L, 0L); // A Saturday.
        memory.set("DB1.DBB40:BYTE[12]", S7Value.of(S7Type.BYTE, dtl));
        assertThat(run("probe-write", port, "--address", "DB1.DBW30:S5TIME", "--address", "DB1.DBB40:DTL", "--yes"))
                .as(err.toString() + out).isZero();
        assertThat(writes.get()).isPositive();
        assertThat(memory.get("DB1.DBB30:BYTE[2]").elements()).containsExactly(0x00L, 0x50L);
        assertThat(memory.get("DB1.DBB40:BYTE[12]").elements()).isEqualTo(dtl);
    }

    /** The client refuses to write NaN: the run does not try it. */
    @Test
    void anArrayWithNanIsNotWritten() throws Exception {
        int port = classic(b -> b);
        List<Object> all = new ArrayList<>(Collections.nCopies(12, 1.0));
        all.set(11, Double.NaN);
        memory.set("DB1.DBB60:REAL[12]", S7Value.of(S7Type.REAL, all));
        assertThat(run("probe-write", port, "--address", "DB1.DBB60:REAL[12]", "--yes")).as(err.toString()).isZero();
        assertThat(json().get("notRun").toString()).contains("write DB1.DBD60:REAL[12]", "is sure for REAL");
        assertThat(writes).hasValue(0);
    }

    /** Ctrl+C can end the question about the certificate: what the run knows is in the file before it. */
    @Test
    void theReportOfS7commComesBeforeTheQuestion() throws Exception {
        int port = classic(b -> b);
        int named = plus(b -> b);
        List<String> early = new ArrayList<>();
        asked = q -> {
            try {
                early.add(Files.readString(report));
            } catch (IOException e) {
                early.add(e.toString());
            }
        };
        answer = Optional.of(false);
        try (ServerSocket both = proxy(port, named, -1, 0)) {
            run("probe", both.getLocalPort(), "--slot", "2", "DB1.DBW0:INT");
        }
        assertThat(early).as(err.toString()).hasSize(1);
        assertThat(early.get(0)).contains("\"complete\": false", "DB1.DBW0:INT");
        assertThat(Files.readString(report)).contains("\"complete\": true");
    }
}
