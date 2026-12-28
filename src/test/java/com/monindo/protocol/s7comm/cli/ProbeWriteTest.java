package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import java.io.PrintWriter;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** {@code s7 probe-write}: the values move and go back, against real servers on the loopback interface. */
@Timeout(90)
class ProbeWriteTest extends ProbeFixture {

    @Test
    void probeWriteMovesTheValueAndPutsItBack() throws Exception {
        int port = classic(b -> b);
        memory.set("DB1.DBB20:STRING[8]", S7Value.string("pump"));
        int code = run("probe-write", port, "--address", "DB1.DBW0:INT", "--address", "DB1.DBX8.1", "--address",
                "DB1.DBB20:STRING[8]", "--yes");
        assertThat(code).as(err.toString() + out).isZero();
        assertThat(writes.get()).isEqualTo(18);
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(7);
        assertThat(memory.get("DB1.DBB8").asLong()).isEqualTo(0xA5);
        assertThat(memory.get("DB1.DBB20:STRING[8]").asText()).isEqualTo("pump");
        assertThat(outcome("s7comm", "write-verified DB1.DBW0:INT")).isEqualTo("pass");
        assertThat(outcome("s7comm", "write-missing-block")).isEqualTo("pass");
        assertThat(check("s7comm", "write DB1.DBX8.1").toString()).contains("otherBits=unchanged");
        assertThat(json().get("targets").toString()).contains("before=7, after=7");
        assertThat((List<?>) json().get("notRestored")).isEmpty();
        // The session left nothing to undo.
        assertThat(Main.run(Console.of(new PrintWriter(out), new PrintWriter(err, true), false, q -> Optional.empty(),
                java.io.InputStream::nullInputStream, env), new PrintWriter(out), new PrintWriter(err), "undo", "--yes")).isZero();
        assertThat(err.toString()).contains("left no value changed");
    }

    @Test
    void probeWriteWithoutPermissionSendsNothing() throws Exception {
        int port = classic(b -> b);
        String[] target = {"--address", "DB1.DBW0:INT"};
        assertThat(run("probe-write", port)).as(err.toString()).isZero();
        assertThat(err.toString()).contains("No write was sent", "--address ADDRESS");
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--dry-run")).isZero();
        assertThat(err.toString()).contains("value 7, then 8, then the first value again, 3 times");
        assertThat(run("probe-write", port, target)).isEqualTo(ExitCode.REFUSED.code());
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes", "--read-only"))
                .isEqualTo(ExitCode.REFUSED.code());
        env.put("S7_READ_ONLY", "true");
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.REFUSED.code());
        env.remove("S7_READ_ONLY");
        for (String a : List.of("Q0.0", "IW0:INT", "T1")) {
            assertThat(run("probe-write", port, "--address", a, "--yes")).as(a).isEqualTo(ExitCode.REFUSED.code());
        }
        Console agent = Console.of(new PrintWriter(out), new PrintWriter(err, true), false, q -> Optional.empty(),
                java.io.InputStream::nullInputStream, env).child(new PrintWriter(out), new PrintWriter(err, true),
                        q -> Optional.empty(), Console.Via.MCP, Optional.empty());
        assertThat(Main.run(agent, new PrintWriter(out), new PrintWriter(err, true), "probe-write", "127.0.0.1", "--port",
                Integer.toString(port), "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(writes).hasValue(0);
        assertThat(report).doesNotExist();
    }

    @Test
    void probeWriteChecksVariables() throws Exception {
        int port = plus(b -> b);
        answer = Optional.of(true);
        assertThat(run("probe-write", port)).as(err.toString()).isZero();
        assertThat(out.toString()).contains("Tank.count").doesNotContain("Tank.counts");
        assertThat(writes).hasValue(0);
        assertThat(run("probe-write", port, "--name", "Tank.count", "--name", "Tank.name", "--name", "Tank.counts"))
                .as(err.toString() + out).isZero();
        for (String way : List.of("write", "write-symbol", "write-verified", "write-symbol-verified")) {
            assertThat(outcome("s7comm-plus", way + " Tank.count")).isEqualTo("pass");
        }
        assertThat(json().get("notRun").toString()).contains("write Tank.counts", "cannot check");
        assertThat(symbols.get("Tank.count").asLong()).isEqualTo(3);
        assertThat(symbols.get("Tank.name").asText()).isEmpty();
        assertThat(writes).hasValue(16);
    }

    @Test
    void aRefusedWriteIsNotApplicable() throws Exception {
        int port = classic(b -> b.policy(AccessPolicy.readOnly()));
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).as(err.toString()).isZero();
        assertThat(outcome("s7comm", "write DB1.DBW0:INT")).isEqualTo("not-applicable");
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(7);
    }

    /** The program of the CPU puts its own value: the run leaves it, and says it. */
    @Test
    void aValueOfSomebodyElseStays() throws Exception {
        int port = classic(b -> b.onWrite(e -> {
            if (writes.incrementAndGet() == 1) {
                memory.set("DB1.DBW0:INT", S7Value.int16(99));
            }
        }).callbackExecutor(Runnable::run));
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(99);
        assertThat(err.toString()).contains("NOT RESTORED: DB1.DBW0:INT, value before 7");
        assertThat(json().get("notRestored").toString()).contains("before=7");
        assertThat(json().get("notRun").toString()).contains("does not hold its value before");
        assertThat(writes).hasValue(1);
    }

    /** A value that moves before the first write is left out. */
    @Test
    void aMovingValueIsLeftOut() throws Exception {
        int port = classic(b -> b);
        Thread program = new Thread(() -> {
            for (int i = 0; !Thread.currentThread().isInterrupted(); i = (i + 1) % 1_000) {
                memory.set("DB1.DBW0:INT", S7Value.int16(i));
                Thread.onSpinWait();
            }
        });
        program.start();
        try {
            run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes");
        } finally {
            program.interrupt();
            program.join();
        }
        assertThat(json().get("notRun").toString()).contains("something else controls it");
        assertThat(writes).hasValue(0);
    }

    /** The network ends after the first write: the report has the value to put back. */
    @Test
    void aLostConnectionIsReported() throws Exception {
        int port = classic(b -> b.onWrite(e -> {
            writes.incrementAndGet();
            new Thread(() -> classic.close()).start();
        }));
        timeout = "300ms";
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes"))
                .isEqualTo(ExitCode.PARTIAL.code());
        if (memory.get("DB1.DBW0:INT").asLong() != 7) {
            assertThat(json().get("notRestored").toString()).contains("before=7");
            assertThat(err.toString()).contains("NOT RESTORED");
        }
    }
}
