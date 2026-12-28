package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.SessionSecurity;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** {@code s7 probe} against real servers on the loopback interface. */
@Timeout(90)
class ProbeTest extends ProbeFixture {

    private static final String SECRET = "tEst-pw";

    @Test
    void probeChecksS7comm() throws Exception {
        env.put("S7_READ_ONLY", "true");
        int port = classic(b -> b);
        int code = run("probe", port, "DB1.DBW0:INT", "DB1.DBD4:REAL", "M0.0", "DB9.DBW0:INT");
        assertThat(json()).containsEntry("schema", "s7comm-probe/1").containsEntry("cpu", "127.0.0.1:" + port);
        for (String name : List.of("slots", "connection", "identity", "state", "clock", "read DB1.DBW0:INT", "missing-block",
                "read-list", "read-plan", "read-octets", "watch", "subscribe", "block-list", "block-info", "long-read",
                "connection-type op")) {
            assertThat(outcome("s7comm", name)).as(name + err).isEqualTo("pass");
        }
        assertThat(check("s7comm", "read DB1.DBW0:INT").toString()).contains("value=7");
        assertThat(outcome("s7comm", "read DB9.DBW0:INT")).isEqualTo("not-applicable");
        assertThat(((Map<?, ?>) json().get("identity")).get("moduleName")).isEqualTo("s7comm-server");
        assertThat(code).as(err.toString()).isZero();
        assertThat(writes).hasValue(0);
        assertThat(err.toString()).contains("dev@monindo.com", "did not send");
        assertThat(out.toString()).contains("s7comm-cli/probe/2");
        assertThat(dirs.resolve("state")).doesNotExist();
    }

    @Test
    void probeNeedsAnAddressForDataBlocksAndCanLeaveTheSubscriptionOut() throws Exception {
        int port = classic(b -> b);
        terminal = true;
        assertThat(run("probe", port, "--slot", "2")).as(err.toString()).isZero();
        assertThat(out.toString()).contains("PROTOCOL", "not run", "TOTAL");
        assertThat(Files.readString(report)).contains("range-reads, subscribe").doesNotContain("\"slots\"");
        assertThat(run("probe", port, "--slot", "2", "--address", "DB1.DBW0:INT", "--no-subscribe")).isZero();
        assertThat(Files.readString(report)).contains("--no-subscribe is given");
        assertThat(run("probe", port, "--tsaps", "03.00,02.00", "M0.0")).isZero();
        assertThat(Files.readString(report)).contains("--tsaps replaces them", "it needs an address of whole octets");
    }

    @Test
    void probeChecksS7commPlusAndNeverShowsThePassword() throws Exception {
        env.put("S7_PASSWORD", SECRET);
        int port = plus(b -> b.password(SECRET.toCharArray()).identity(
                new CpuIdentity("6ES7 515-2AM02-0AB0", "2.9.4", "bench", "PLC_1", "CPU 1515-2 PN", "SVL9BL01", "")));
        int code = run("probe", port, "--certificate", plus.certificateSha256(), "DB1.DBW0:INT");
        for (String name : List.of("certificate", "session", "identity", "state", "clock", "data-blocks", "browse", "symbols",
                "symbols-of-block", "missing-name", "read Tank.count", "read-list", "read-plan", "read-symbol",
                "without-checksums", "subscribe")) {
            assertThat(outcome("s7comm-plus", name)).as(name + Files.readString(report)).isEqualTo("pass");
        }
        assertThat(check("s7comm-plus", "read Tank.count").toString()).contains("value=3", "programChecked=true");
        assertThat(code).as(out.toString()).isZero();
        assertThat(Files.readString(report) + out + err).doesNotContain(SECRET);
        assertThat(writes).hasValue(0);
        assertThat(run("probe", port, "--certificate", plus.certificateSha256(), "--name", "Tank.count", "--name", "Tank.none",
                "--no-subscribe")).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(outcome("s7comm-plus", "symbol Tank.none")).isEqualTo("fail");
    }

    @Test
    void aPersonTrustsTheCertificateForOneRun() throws Exception {
        int port = plus(b -> b);
        run("probe", port);
        assertThat(json().get("notRun").toString()).contains("--certificate " + plus.certificateSha256());
        assertThat(Files.readString(report)).doesNotContain("\"session\"");
        answer = Optional.of(false);
        run("probe", port);
        assertThat(Files.readString(report)).doesNotContain("\"session\"");
        answer = Optional.of(true);
        run("probe", port);
        assertThat(outcome("s7comm-plus", "session")).isEqualTo("pass");
        assertThat(err.toString()).contains(plus.certificateSha256()).contains("Trust it for this run?");
        assertThat(run("probe", port, "--certificate", "00".repeat(32))).isEqualTo(ExitCode.PARTIAL.code());
        assertThat(outcome("s7comm-plus", "session")).isEqualTo("fail");
    }

    @Test
    void aSessionWithoutTlsNeedsTheOption() throws Exception {
        int port = plus(b -> b.weakestSecurity(SessionSecurity.SESSION_KEY).offerTls(false));
        run("probe", port);
        assertThat(json().get("notRun").toString()).contains("--weakest-security session-key");
        assertThat(run("probe", port, "--weakest-security", "session-key", "--public-key", plus.cpuPublicKey()))
                .as(Files.readString(report)).isZero();
        assertThat(outcome("s7comm-plus", "session")).isEqualTo("variant");
        assertThat(run("probe", port, "--weakest-security", "weak")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void withoutAnAnswerThereIsNoReport() throws Exception {
        int port = classic(b -> b);
        classic.close();
        timeout = "300ms";
        assertThat(run("probe", port)).isEqualTo(ExitCode.NO_ANSWER.code());
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.NO_ANSWER.code());
        assertThat(report).doesNotExist();
        assertThat(run("probe", port, "--classic-password", "x")).isEqualTo(ExitCode.USAGE.code());
    }

    @Test
    void aReportThatCannotBeWrittenStillShowsItsResults() throws Exception {
        int port = classic(b -> b);
        report = Files.createFile(dirs.resolve("file")).resolve("report.json"); // No directory.
        assertThat(run("probe", port, "M0.0")).isEqualTo(ExitCode.INTERNAL.code());
        assertThat(out.toString()).contains("s7comm-probe/1", "read M0.0").contains("\"file\": null");
        assertThat(err.toString()).contains("--file").doesNotContain("report written");
        assertThat(run("probe-write", port, "--address", "DB1.DBW0:INT", "--yes")).isEqualTo(ExitCode.INTERNAL.code());
        assertThat(err.toString()).contains("--file", "No write was sent");
        assertThat(writes).hasValue(0);
    }
}
