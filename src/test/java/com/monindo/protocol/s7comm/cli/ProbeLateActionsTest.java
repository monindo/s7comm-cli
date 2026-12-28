package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The clock, a stop and the restarts of {@code probe-write} when an answer or a line of the audit trail is missing. */
@Timeout(90)
class ProbeLateActionsTest extends ProbeFixture {

    private static final int STOP = 0x29;
    private static final int START = 0x28;

    /** The CPU gives no state during the wait, then runs: the stop can still come. */
    @Test
    void aStopThatNobodySawIsAnAlarm() throws Exception {
        int port = classic(b -> b);
        timeout = "300ms";
        try (ServerSocket late = ProbeFaultsTest.proxy(port, port, STOP, 60_000, 11_500)) {
            assertThat(run("probe-write", late.getLocalPort(), "--slot", "2", "--stop", "--yes", "--confirm-stop"))
                    .isEqualTo(ExitCode.PARTIAL.code());
        }
        assertThat(check("s7comm", "stop").toString()).contains("after=UNKNOWN", "end=RUN");
        assertThat(json().get("alarms").toString()).contains("THE STOP HAD NO ANSWER", "can stop later");
    }

    /** The restart can come later: no other one follows. */
    @Test
    void aRestartWithoutAnAnswerIsAnAlarm() throws Exception {
        List<Object> states = new CopyOnWriteArrayList<>();
        int port = classic(b -> b.onStateChange(states::add));
        timeout = "300ms";
        try (ServerSocket late = ProbeFaultsTest.proxy(port, port, START, 60_000)) {
            assertThat(run("probe-write", late.getLocalPort(), "--slot", "2", "--warm-restart", "--cold-restart", "--yes",
                    "--confirm-warm-restart", "--confirm-cold-restart")).isEqualTo(ExitCode.PARTIAL.code());
        }
        assertThat(json().get("alarms").toString()).contains("THE WARM RESTART HAD NO ANSWER", "can restart later");
        assertThat(json().get("notRun").toString()).contains("name=cold-restart");
        assertThat(states).isEmpty();
    }

    /** After an alarm of one protocol, nothing disturbs the CPU over the other one. */
    @Test
    void anAlarmEndsTheActionsOfBothProtocols() throws Exception {
        int port = classic(b -> b);
        int named = plus(b -> b);
        timeout = "1s";
        answer = Optional.of(true);
        try (ServerSocket late = ProbeFaultsTest.proxy(port, named, STOP, 60_000)) {
            run("probe-write", late.getLocalPort(), "--slot", "2", "--stop", "--set-clock", "--yes", "--confirm-stop",
                    "--confirm-set-clock");
        }
        assertThat(json().get("alarms").toString()).contains("THE STOP HAD NO ANSWER");
        assertThat(json().get("notRun").toString()).contains("protocol=s7comm-plus, name=set-clock", "protocol=s7comm-plus, name=stop");
    }

    /** The restart was sent, and its line is lost: the run still looks at the CPU, and names what it leaves out. */
    @Test
    void aRestartWithoutItsLineIsStillChecked() throws Exception {
        Path audit = dirs.resolve("a.jsonl");
        int port = classic(b -> b);
        // The proxy holds the restart after its first line: the trail breaks before the second one, in each run.
        Thread breaks = Thread.ofVirtual().start(() -> {
            try {
                while (!Files.exists(audit) || !Files.readString(audit).contains("asked")) {
                    TimeUnit.MILLISECONDS.sleep(10);
                }
                Files.delete(audit);
                Files.createDirectory(audit);
            } catch (java.io.IOException | InterruptedException x) {
                throw new IllegalStateException(x);
            }
        });
        try (ServerSocket late = ProbeFaultsTest.proxy(port, port, START, 700)) {
            run("probe-write", late.getLocalPort(), "--slot", "2", "--warm-restart", "--cold-restart", "--yes",
                    "--confirm-warm-restart", "--confirm-cold-restart", "--audit-file", audit.toString());
        }
        breaks.interrupt();
        assertThat(check("s7comm", "warm-restart").toString()).as(err.toString()).contains("end=RUN", "audit");
        assertThat(json().get("notRun").toString()).contains("name=cold-restart", "the audit trail is not complete");
    }

    @Test
    void aWrongSettingLeavesNoReport() throws Exception {
        int port = classic(b -> b);
        assertThat(run("probe", port, "--slot", "2", "--user", "bob")).isEqualTo(ExitCode.USAGE.code());
        assertThat(err.toString()).contains("S7_PASSWORD");
        assertThat(report).doesNotExist();
    }
}
