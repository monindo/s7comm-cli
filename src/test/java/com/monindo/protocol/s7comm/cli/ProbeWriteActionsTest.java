package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.ReturnCode;
import com.monindo.protocol.s7comm.S7Value;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.io.PrintWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** {@code s7 probe-write}: long values, the disruptive checks and the audit trail. */
@Timeout(90)
class ProbeWriteActionsTest extends ProbeFixture {

    @Test
    void aLongValueNeedsTheOption() throws Exception {
        int port = classic(b -> b);
        assertThat(run("probe-write", port, "--address", "DB1.DBB100:BYTE[1000]", "--yes")).as(err.toString()).isZero();
        assertThat(check("s7comm", "write DB1.DBB100:BYTE[1000]").toString()).contains("--split-writes");
        assertThat(writes).hasValue(0);
        assertThat(run("probe-write", port, "--address", "DB1.DBB100:BYTE[1000]", "--yes", "--split-writes")).isZero();
        assertThat(outcome("s7comm", "write DB1.DBB100:BYTE[1000]")).isEqualTo("pass");
        assertThat(memory.get("DB1.DBB100").asLong()).isZero();
    }

    @Test
    void theDisruptiveChecksNeedTheirOwnConfirmation() throws Exception {
        int port = classic(b -> b);
        List<Object> states = new java.util.concurrent.CopyOnWriteArrayList<>();
        assertThat(run("probe-write", port, "--stop", "--yes")).isEqualTo(ExitCode.REFUSED.code());
        assertThat(err.toString()).contains("--confirm-stop");
        assertThat(report).doesNotExist();
        assertThat(run("probe-write", port, "--stop", "--yes", "--dry-run")).isZero();
        classic.close();
        port = classic(b -> b.onStateChange(states::add));
        assertThat(run("probe-write", port, "--stop", "--set-clock", "--warm-restart", "--cold-restart", "--yes",
                "--confirm-stop", "--confirm-set-clock", "--confirm-warm-restart", "--confirm-cold-restart"))
                .as(err.toString() + out).isZero();
        for (String name : List.of("set-clock", "stop", "warm-restart", "cold-restart")) {
            assertThat(outcome("s7comm", name)).as(name).isEqualTo("pass");
        }
        assertThat(states.toString()).startsWith("[STOP");
        assertThat(classic.state().toString()).isEqualTo("RUN");
    }

    @Test
    void theDisruptiveChecksWorkOverS7commPlus() throws Exception {
        int port = plus(b -> b);
        answer = Optional.of(true);
        assertThat(run("probe-write", port, "--stop", "--set-clock", "--warm-restart")).as(err.toString() + out).isZero();
        assertThat(outcome("s7comm-plus", "stop")).isEqualTo("pass");
        assertThat(outcome("s7comm-plus", "set-clock")).isEqualTo("pass");
        assertThat(json().get("notRun").toString()).contains("warm and cold restart");
        assertThat(plus.state().toString()).isEqualTo("RUN");
    }

    /** Without the audit trail, no change starts. */
    @Test
    void theAuditTrailComesFirst() throws Exception {
        int port = classic(b -> b);
        Path directory = Files.createDirectory(dirs.resolve("audit"));
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes", "--audit-file", directory.toString()))
                .isEqualTo(ExitCode.INTERNAL.code());
        assertThat(writes).hasValue(0);
        assertThat(json().get("notRun").toString()).contains("audit trail");
    }

    /** The CPU takes each write after the client gave it up: the run finds the value, and puts the one before back. */
    @Test
    void aWriteWithoutAnAnswerCountsAsSent() throws Exception {
        java.util.concurrent.Executor late = java.util.concurrent.CompletableFuture.delayedExecutor(500,
                java.util.concurrent.TimeUnit.MILLISECONDS);
        AtomicInteger first = new AtomicInteger();
        int port = classic(b -> b.writeHandler(e -> first.incrementAndGet() > 1
                ? java.util.concurrent.CompletableFuture.completedFuture(ReturnCode.SUCCESS)
                : java.util.concurrent.CompletableFuture.supplyAsync(() -> ReturnCode.SUCCESS, late),
                java.time.Duration.ofSeconds(5)));
        timeout = "300ms";
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(outcome("s7comm", "write DB1.DBW0:INT")).isEqualTo("no-answer");
        // Either the value went back, or the report says that it did not.
        long now = memory.get("DB1.DBW0:INT").asLong();
        assertThat(now == 7 || json().get("notRestored").toString().contains("before=7")).as(now + err.toString()).isTrue();
    }

    private int undo(String... more) {
        PrintWriter o = new PrintWriter(out, true);
        List<String> args = new java.util.ArrayList<>(List.of("undo", "--yes"));
        args.addAll(List.of(more));
        return Main.run(Console.of(o, o, false, q -> java.util.Optional.empty(), java.io.InputStream::nullInputStream, env), o, o,
                args.toArray(String[]::new));
    }

    /** After a run that was killed: with the line of the result, and before it. */
    @Test
    void undoWorksAfterAKilledRun() throws Exception {
        int port = classic(b -> b);
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isZero();
        Path audit = dirs.resolve("state").resolve("audit.jsonl");
        List<String> lines = Files.readAllLines(audit);
        for (int kept = 1; kept <= 3; kept++) { // Asked; done; the way back asked.
            Files.write(audit, lines.subList(0, kept));
            memory.set("DB1.DBW0:INT", S7Value.int16(8));
            assertThat(undo()).as(kept + out.toString()).isZero();
            assertThat(memory.get("DB1.DBW0:INT").asLong()).as("%d lines", kept).isEqualTo(7);
        }
        // The CPU did not take the write, or somebody else wrote.
        Files.write(audit, lines.subList(0, 1));
        assertThat(undo()).isZero();
        assertThat(out.toString()).contains("holds the value before the write already");
        memory.set("DB1.DBW0:INT", S7Value.int16(99));
        assertThat(undo()).isEqualTo(ExitCode.REFUSED.code());
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(99);
    }

    /** The answer never came: the trail says it, and undo looks at the CPU. */
    @Test
    void undoTakesAWriteWithoutAnAnswer() throws Exception {
        java.util.concurrent.CompletableFuture<ReturnCode> never = new java.util.concurrent.CompletableFuture<>();
        int port = classic(b -> b.writeHandler(e -> never, java.time.Duration.ofSeconds(20)));
        timeout = "300ms";
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(Files.readString(dirs.resolve("state").resolve("audit.jsonl"))).contains("\"unknown\":true");
        classic.close();
        int again = classic(b -> b);
        memory.set("DB1.DBW0:INT", S7Value.int16(8));
        Path audit = dirs.resolve("state").resolve("audit.jsonl");
        Files.writeString(audit, Files.readString(audit).replace(":" + port, ":" + again).replace("\"port\":" + port,
                "\"port\":" + again));
        assertThat(undo()).as(out.toString()).isZero();
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(7);
    }

    /** A run whose writes were all refused left nothing: undo takes the write before it. */
    @Test
    void aRefusedRunDoesNotHideAnEarlierWrite() throws Exception {
        int port = classic(b -> b.policy(com.monindo.protocol.s7comm.server.AccessPolicy.builder().allowDataBlock(1).build()));
        PrintWriter o = new PrintWriter(out = new java.io.StringWriter(), true);
        assertThat(Main.run(Console.of(o, o, false, q -> java.util.Optional.empty(), java.io.InputStream::nullInputStream, env),
                o, o, "write", "127.0.0.1", "--port", Integer.toString(port), "DB1.DBW0:INT", "30", "--yes")).isZero();
        assertThat(run("probe-write", port, "--address", "MW2:INT", "--yes")).as(err.toString()).isZero();
        assertThat(outcome("s7comm", "write MW2:INT")).isEqualTo("not-applicable");
        assertThat(undo()).as(out.toString()).isZero();
        assertThat(memory.get("DB1.DBW0:INT").asLong()).isEqualTo(7);
    }

    @Test
    void theWarningOnSafetyProgramsComesBeforeTheQuestion() throws Exception {
        int port = classic(b -> b);
        run("probe-write", port, "--address", "DB1.DBW0:INT");
        assertThat(err.toString()).contains("cannot tell whether DB1.DBW0:INT belong to a safety program");
        assertThat(err.toString().indexOf("safety program")).isLessThan(err.toString().indexOf("no terminal can confirm"));
        assertThat(writes).hasValue(0);
    }
}
