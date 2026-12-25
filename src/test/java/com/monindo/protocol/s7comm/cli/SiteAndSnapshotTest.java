package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Value;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Site profiles, snapshots, and the way back of a write. */
@Timeout(60)
class SiteAndSnapshotTest {

    @TempDir
    private Path dir;
    private TestCpu cpu;

    @BeforeEach
    void start() throws IOException {
        cpu = new TestCpu(dir);
    }

    @AfterEach
    void stop() {
        cpu.close();
    }

    @Test
    void aProfileNamesCpusAndAddresses() throws Exception {
        assertThat(cpu.run("site").err()).contains("no profile");
        cpu.profile("");
        assertThat(cpu.run("site").out()).contains("\"lab\"");
        assertThat(cpu.run("site", "lab").out()).contains("press", "DB1.DBD4:REAL");
        assertThat(cpu.run("read", "--site", "lab", "press", "speed", "DB1.DBB1").out()).contains("\"name\": \"speed\"",
                "\"value\": 0.1", "\"address\": \"DB1.DBB1\"");
        assertThat(cpu.run("read", "--site", "lab", "press", "speed", "-o", "table").out()).startsWith("NAME");
        assertThat(cpu.run("read", "--site", "lab", "press", "sped").err()).contains("no such name");
        cpu.env.put("S7_SITE", dir.resolve("config/sites/lab.json").toString());
        assertThat(cpu.run("site").out()).contains("press");
        assertThat(cpu.run("site", "--list").out()).contains("s7comm-cli/sites/1");
        assertThat(cpu.run("site", "--list", "lab").code()).isEqualTo(2);
        assertThat(cpu.run("write", "press", "counter", "8", "--yes").code()).isZero();
        assertThat(cpu.counter()).isEqualTo(8);
        assertThat(cpu.run("watch", "press", "speed", "--count", "1").out()).contains("speed");
        // An option replaces the setting of the profile.
        assertThat(cpu.run("info", "press", "--port", "1", "--timeout", "500ms").code()).isEqualTo(3);
        assertThat(cpu.run("info", "press", "--tsaps", "01.00,01.02").code()).isZero();
    }

    @Test
    void aProfileCanLockTheChanges() throws Exception {
        cpu.profile(", \"readOnly\": true");
        TestCpu.Run r = cpu.run("write", "--site", "lab", "press", "counter", "8", "--yes");
        assertThat(r.code()).isEqualTo(ExitCode.REFUSED.code());
        assertThat(r.err()).contains("the site profile is read-only");
        cpu.env.put("S7_READ_ONLY", "true");
        assertThat(cpu.cpu("write", "DB1.DBW0:INT", "8", "--yes").err()).contains("S7_READ_ONLY");
        cpu.env.put("S7_READ_ONLY", "false");
        assertThat(cpu.cpu("write", "DB1.DBW0:INT", "8", "--yes").code()).isZero();
    }

    @Test
    void aMistakeInAProfileStopsTheCommand() throws Exception {
        Map<String, String> wrong = new LinkedHashMap<>();
        String head = "{\"schema\": \"s7comm-site/1\", ";
        wrong.put("[]", "not an object");
        wrong.put("{}", "schema is missing");
        wrong.put("{\"schema\": \"x\"}", "schema must be");
        wrong.put(head + "\"cpu\": {}}", "unknown key: cpu");
        wrong.put(head + "\"readOnly\": 1}", "readOnly must be true or false");
        wrong.put(head + "\"cpus\": {\"a\": 1}}", "cpus.a must be an object");
        wrong.put(head + "\"cpus\": {\"a\": null}}", "cpus.a must be an object");
        wrong.put(head + "\"cpus\": {\"1\": {\"host\": \"h\"}}}", "a name starts with a letter");
        wrong.put(head + "\"cpus\": {\"a\": {}}}", "cpus.a.host is missing");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"sloot\": 1}}}", "unknown key: cpus.a.sloot");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"port\": 70000}}}", "cpus.a.port must be 0 to 65535");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"type\": \"x\"}}}", "cpus.a.type");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"addresses\": {\"x\": \"y\"}}}}", "not an address: y");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"addresses\": {\"x\": null}}}}", "not an address");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"addresses\": {\"MW2\": \"MW4\"}}}}",
                "a name must not be an address");
        wrong.put(head + "\"mcp\": {\"writable\": [1]}}", "a list of texts");
        wrong.put(head + "\"mcp\": {\"writable\": [\"b MW0\"]}}", "needs the name of a CPU");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\"}}, \"mcp\": {\"writable\": [\"a x\"]}}", "nor the name of one");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"variables\": {\"x\": \"\"}}}}", "the name of a variable is missing");
        wrong.put(head + "\"cpus\": {\"a\": {\"host\": \"h\", \"weakestSecurity\": \"low\"}}}", "tls, session-key or none");
        wrong.put(head + "\"mcp\": {\"writableVariables\": [\"b x\"]}}", "needs the name of a CPU");
        Path file = dir.resolve("p.json");
        for (Map.Entry<String, String> e : wrong.entrySet()) {
            Files.writeString(file, e.getKey());
            TestCpu.Run r = cpu.run("site", file.toString());
            assertThat(r.code()).as(e.getKey()).isEqualTo(ExitCode.USAGE.code());
            assertThat(r.err()).as(e.getKey()).contains(e.getValue());
        }
        assertThat(cpu.run("site", "none").err()).contains("the file does not exist");
        assertThat(cpu.run("site", "a b").err()).contains("not the name");
    }

    @Test
    void aSnapshotComparesWithTheCpuAndStartsASimulator() throws Exception {
        cpu.profile("");
        String a = dir.resolve("a.json").toString();
        assertThat(cpu.run("snapshot", "--site", "lab", "press", "--data-blocks", "--file", a).code()).isZero();
        assertThat(cpu.run("snapshot", "--site", "lab", "press", "--file", a).err()).contains("the file exists");
        assertThat(cpu.run("diff", a, "--live", "--site", "lab", "press").out()).contains("\"changes\": []");
        cpu.memory.set("DB1.DBW0:INT", S7Value.int16(9));
        TestCpu.Run live = cpu.run("diff", a, "--live", "--site", "lab", "press");
        assertThat(live.code()).isZero();
        assertThat(live.out()).contains("\"name\": \"counter\"", "\"before\": 7", "\"after\": 9",
                "DB1.DBB0:BYTE[256] #1");
        String b = dir.resolve("b.json").toString();
        assertThat(cpu.cpu("snapshot", "DB1.DBW0:INT", "DB9.DBB0", "--file", b).code()).isEqualTo(6);
        assertThat(cpu.run("diff", a, b, "-o", "table").out()).contains("removed", "added", "value");
        assertThat(cpu.run("diff", b, b).code()).isEqualTo(6);
        assertThat(cpu.cpu("snapshot").err()).contains("nothing to read");
        assertThat(cpu.cpu("snapshot", "T1", "M0.0", "-o", "table").out()).contains("T1");
        TestCpu.Run sim = cpu.run("sim", "--port", "0", "--for", "50ms", "--from", a);
        assertThat(sim.code()).as(sim.err()).isZero();
        Files.writeString(Path.of(b), "{\"schema\": \"s7comm-cli/snapshot/1\", \"values\": [{\"address\": \"MB900\", "
                + "\"value\": 1}]}");
        assertThat(cpu.run("sim", "--port", "0", "--for", "50ms", "--from", b).err()).contains("not in the simulated CPU");
    }

    @Test
    void aFileThatIsNoSnapshotIsRefused() throws Exception {
        Path f = dir.resolve("x.json");
        String head = "{\"schema\": \"s7comm-cli/snapshot/1\", \"values\": ";
        for (String text : new String[] {"x", "{}", head + "1}", head + "[1]}", head + "[{\"address\": \"MB0\"}]}",
            head + "[{\"address\": \"MB0\", \"value\": \"x\"}]}", head + "[{\"address\": \"nothing\"}]}"}) {
            Files.writeString(f, text);
            assertThat(cpu.run("diff", f.toString(), f.toString()).code()).as(text).isEqualTo(2);
        }
        assertThat(cpu.run("diff", dir.resolve("none").toString(), f.toString()).code()).isEqualTo(2);
    }

    @Test
    void undoWritesTheValueBeforeBack() throws Exception {
        assertThat(cpu.run("undo", "--yes").err()).contains("no write to undo");
        cpu.memory.set("DB1.DBB20:STRING[10]", S7Value.string("")); // As the program of a CPU declares it.
        for (String[] w : new String[][] {{"DB1.DBW0:INT", "8"}, {"DB1.DBD4:REAL", "2.5"}, {"DB1.DBD8:TIME", "250ms"},
            {"DB1.DBB20:STRING[10]", "a b"}, {"DB1.DBB40:LWORD", "0xFFFFFFFFFFFFFFFF"}, {"DB1.DBX50.1", "true"},
            {"DB1.DBB60:BYTE[2]", "1", "2"}}) {
            S7Value before = cpu.memory.get(w[0]);
            String[] args = java.util.stream.Stream.concat(java.util.Arrays.stream(w), java.util.stream.Stream.of(
                    "--yes")).toArray(String[]::new);
            assertThat(cpu.cpu("write", args).code()).as(w[0]).isZero();
            assertThat(cpu.memory.get(w[0])).as(w[0]).isNotEqualTo(before);
            assertThat(cpu.run("undo").code()).isEqualTo(ExitCode.REFUSED.code());
            assertThat(cpu.run("undo", "--dry-run").err()).contains("would write back " + w[0]);
            TestCpu.Run undo = cpu.run("undo", "--yes");
            assertThat(undo.code()).as(w[0] + undo.err()).isZero();
            assertThat(cpu.memory.get(w[0])).as(w[0]).isEqualTo(before);
            assertThat(cpu.run("undo", "--yes").err()).contains("already");
        }
        assertThat(cpu.cpu("write", "DB1.DBW0:INT", "8", "--yes").code()).isZero();
        cpu.memory.set("DB1.DBW0:INT", S7Value.int16(9));
        assertThat(cpu.run("undo", "--yes").err()).contains("holds 9 now");
        assertThat(cpu.counter()).isEqualTo(9);
    }

    @Test
    void theAuditTrailShowsTheSessions() throws Exception {
        assertThat(cpu.run("audit").out()).contains("\"lines\": []");
        assertThat(cpu.cpu("write", "DB1.DBW0:INT", "8", "--yes").code()).isZero();
        assertThat(cpu.cpu("write", "DB2.DBW0:INT", "8", "--yes").code()).isEqualTo(4);
        Files.writeString(cpu.audit(), "{\"cut", java.nio.file.StandardOpenOption.APPEND);
        TestCpu.Run audit = cpu.run("audit");
        assertThat(audit.out()).contains("asked", "done", "failed: ");
        assertThat(cpu.run("audit", "--count", "1", "-o", "table").out().lines().count()).isEqualTo(2);
        assertThat(cpu.run("audit", "--count", "0").code()).isEqualTo(2);
        Matcher m = Pattern.compile("\"session\": \"([0-9a-f]{8})\"").matcher(audit.out());
        String last = null;
        while (m.find()) {
            last = m.group(1);
        }
        assertThat(cpu.run("undo", "--session", last, "--yes").err()).contains("did not succeed");
        assertThat(cpu.run("undo", "--session", "none", "--yes").err()).contains("no session");
        cpu.profile("");
        assertThat(cpu.run("undo", "--site", "lab", "--yes").err()).contains("without a site profile");
    }
}
