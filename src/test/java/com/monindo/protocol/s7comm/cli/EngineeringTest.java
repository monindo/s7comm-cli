package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The commands for a whole plant: describe, version, doctor, survey, and checkout with its way back. */
@Timeout(90)
class EngineeringTest {

    @TempDir
    private Path dir;
    private TestCpu cpu;
    private S7PlusServer named;
    private final SymbolMemory memory = SymbolMemory.builder().dataBlock(1, "Tank", b -> b.variable("level", S7Type.REAL)
            .variable("count", S7Type.INT).array("list", S7Type.INT, 0, 2).text("name", S7Type.STRING, 10)
            .structure("limits", l -> l.variable("high", S7Type.REAL))).tags(S7Area.MARKERS, t -> t.variable("Start",
            S7Type.BOOL)).build();

    @BeforeEach
    void start() throws Exception {
        cpu = new TestCpu(dir);
        memory.set("Tank.level", S7Value.real(12.5f));
        named = S7PlusServer.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).memory(memory)
                .policy(AccessPolicy.builder().allowDataBlock(1).build()).build();
        named.start();
        Path sites = Files.createDirectories(dir.resolve("config").resolve("sites"));
        Files.writeString(sites.resolve("lab.json"), """
                {"schema": "s7comm-site/1", "cpus": {
                  "press": {"host": "127.0.0.1", "port": %d, "addresses": {"counter": "DB1.DBW0:INT"}},
                  "tank": {"host": "127.0.0.1", "port": %d, "certificate": "%s", "variables": {"count": "Tank.count"}}}}
                """.formatted(cpu.port(), named.address().getPort(), named.certificateSha256()));
    }

    @AfterEach
    void stop() {
        named.close();
        cpu.close();
    }

    private static Map<String, Object> json(TestCpu.Run r) throws Exception {
        return JsonReader.readObject(r.out());
    }

    @Test
    void describeGivesTheCommandsTheCodesAndTheLimits() throws Exception {
        TestCpu.Run r = cpu.run("describe");
        assertThat(r.code()).isZero();
        Map<String, Object> d = json(r);
        assertThat(d).containsEntry("schema", "s7comm-cli/describe/1").containsEntry("command", "s7");
        assertThat((List<?>) d.get("exitCodes")).hasSize(ExitCode.values().length);
        assertThat((List<?>) d.get("limits")).hasSize(Limits.ROWS.size());
        List<?> commands = (List<?>) d.get("commands");
        assertThat(commands).filteredOn(c -> Boolean.TRUE.equals(((Map<?, ?>) c).get("changesCpu")))
                .extracting(c -> String.valueOf(((Map<?, ?>) c).get("command"))).containsExactly("s7 checkout", "s7 clock", "s7 cpu", "s7 probe-write",
                        "s7 undo", "s7 write");
        assertThat(r.out()).contains("s7 plus write", "s7 skills install").doesNotContain("${");
    }

    @Test
    void versionNamesTheParts() throws Exception {
        assertThat((Map<?, ?>) json(cpu.run("version")).get("libraries")).hasSize(3);
        assertThat(cpu.run("version", "-o", "table").out()).contains("s7comm-client", "Java ");
    }

    @Test
    void doctorChecksTheWayToEachCpu() throws Exception {
        TestCpu.Run r = cpu.run("doctor");
        assertThat(r.code()).as(r.out()).isZero();
        assertThat(r.out()).contains("none; give --site");
        r = cpu.run("doctor", "--site", "lab", "-o", "table");
        // The CPU that speaks S7comm-plus only refuses the check by address.
        assertThat(r.code()).as(r.out()).isEqualTo(6);
        assertThat(r.out()).contains("press by address  ", "session tls", "asked before each one");
        assertThat(cpu.run("doctor", "--site", "lab").out()).contains("\"class\"", "\"hints\"");
        assertThat(cpu.run("doctor", "--site", "none").code()).isEqualTo(6);
        Files.writeString(dir.resolve("file"), "");
        cpu.env.put("S7_STATE_DIR", dir.resolve("file").toString());
        assertThat(cpu.run("doctor").code()).isEqualTo(6);
    }

    @Test
    void surveyReadsTheCpusOfTheProfile() throws Exception {
        Path out = dir.resolve("out");
        TestCpu.Run r = cpu.run("survey", "--site", "lab", "--snapshots", out.toString());
        assertThat(r.out()).contains("\"cpu\": \"press\"", "\"protectionLevel\"", "\"security\": \"tls\"");
        assertThat(out.resolve("1-press.json")).content().contains("\"counter\"");
        assertThat(out.resolve("2-tank-names.json")).content().contains("Tank.count");
        assertThat(cpu.run("survey", "--site", "lab", "--snapshots", out.toString()).err()).contains("the file exists");
        assertThat(cpu.run("survey").code()).isEqualTo(2);
        r = cpu.run("survey", "127.0.0.1", "--port", "1", "--timeout", "300ms", "-o", "table");
        assertThat(r.code()).isEqualTo(3);
        assertThat(r.out()).contains("127.0.0.1");
    }

    private Path plan(String steps) throws Exception {
        return Files.writeString(dir.resolve("plan.json"), "{\"schema\": \"s7comm-checkout/1\", \"title\": \"A | <b>\", "
                + "\"steps\": [" + steps + "]}");
    }

    @Test
    void checkoutWritesComparesAndTakesBack() throws Exception {
        String file = plan("""
                {"name": "idle", "cpu": "press", "read": "counter", "equals": 7},
                {"name": "test", "cpu": "press", "write": "counter", "value": 20, "min": 20, "max": 20},
                {"name": "back", "cpu": "press", "read": "counter", "equals": 7, "within": "1s"},
                {"name": "kept", "cpu": "press", "write": "DB1.DBB20:BYTE[2]", "value": [1, 2], "restore": false},
                {"name": "by name", "cpu": "tank", "byName": true, "write": "count", "value": 5, "read": "Tank.level",
                 "min": 12, "max": 13},
                {"name": "wrong", "cpu": "tank", "byName": true, "read": "Tank.level", "equals": 1.5}""").toString();
        assertThat(cpu.run("checkout", file, "--site", "lab").code()).isEqualTo(5);
        TestCpu.Run dry = cpu.run("checkout", file, "--site", "lab", "--dry-run");
        assertThat(dry.err()).contains("would write DB1.DBW0:INT, value 20, value before 7 on press", "Tank.count");
        assertThat(dry.out()).isEmpty();
        assertThat(cpu.audit()).doesNotExist();
        String report = dir.resolve("r.md").toString();
        String junit = dir.resolve("r.xml").toString();
        TestCpu.Run r = cpu.run("checkout", file, "--site", "lab", "--yes", "--report", report, "--junit", junit);
        assertThat(r.code()).as(r.err()).isEqualTo(6);
        assertThat(json(r)).containsEntry("passed", 5L).containsEntry("failed", 1L);
        assertThat(cpu.counter()).isEqualTo(7);
        assertThat(memory.get("Tank.count").asLong()).isZero();
        assertThat(Path.of(report)).content().contains("# A \\| &lt;b>", "| wrong | fail |");
        assertThat(Path.of(junit)).content().contains("tests=\"6\" failures=\"1\"", "&lt;b&gt;");
        assertThat(cpu.run("checkout", file, "--site", "lab", "--yes", "--junit", junit).err()).contains("the file exists");
        // Only the value that stayed goes back.
        assertThat(cpu.run("undo", "--site", "lab", "--yes").out()).contains("DB1.DBB20:BYTE[2]");
        assertThat(cpu.memory.get("DB1.DBB20:BYTE[2]").elements()).containsExactly(0L, 0L);
    }

    @Test
    void undoTakesEachChangeOfACheckoutBack() throws Exception {
        String file = plan("""
                {"name": "a", "cpu": "press", "write": "DB1.DBW10:INT", "value": 1, "restore": false},
                {"name": "b", "cpu": "press", "write": "DB1.DBW12:INT", "value": 2, "restore": false},
                {"name": "c", "cpu": "press", "write": "DB1.DBW10:INT", "value": 3, "restore": false},
                {"name": "d", "cpu": "press", "write": "DB2.DBW0:INT", "value": 3, "restore": false}""").toString();
        TestCpu.Run r = cpu.run("checkout", file, "--site", "lab", "--yes", "-o", "table");
        assertThat(r.out()).contains("error"); // The server refuses the data block 2.
        cpu.memory.set("DB1.DBW12:INT", S7Value.int16(9));
        TestCpu.Run undo = cpu.run("undo", "--site", "lab", "--yes");
        assertThat(undo.code()).isEqualTo(6);
        assertThat(undo.err()).contains("holds 9 now");
        assertThat(cpu.memory.get("DB1.DBW10:INT").asLong()).isZero();
        assertThat(cpu.memory.get("DB1.DBW12:INT").asLong()).isEqualTo(9);
        String restored = plan("{\"name\": \"a\", \"cpu\": \"press\", \"write\": \"counter\", \"value\": 1}").toString();
        assertThat(cpu.run("checkout", restored, "--site", "lab", "--yes").code()).isZero();
        List<String> lines = Files.readAllLines(cpu.audit());
        String clean = lines.get(lines.size() - 1).replaceAll(".*\"session\":\"([^\"]+)\".*", "$1");
        assertThat(cpu.run("undo", "--site", "lab", "--yes", "--session", clean).err()).contains("left no value changed");
        // A run that left nothing does not hide the one before it.
        assertThat(cpu.run("undo", "--site", "lab", "--yes").err()).contains("holds 9 now");
    }

    @Test
    void aStepWithoutAnAnswerIsAnError() throws Exception {
        String file = plan("{\"name\": \"a\", \"cpu\": \"127.0.0.1\", \"write\": \"MW0\", \"value\": 1}, "
                + "{\"name\": \"b\", \"cpu\": \"127.0.0.1\", \"read\": \"MW0\", \"min\": 1}").toString();
        TestCpu.Run r = cpu.run("checkout", file, "--port", "1", "--timeout", "300ms", "--yes");
        assertThat(r.code()).isEqualTo(6);
        assertThat(json(r)).containsEntry("failed", 2L);
        assertThat(cpu.audit()).doesNotExist();
    }

    @Test
    void aMistakeInAPlanStopsTheCommand() throws Exception {
        String at = "\"name\": \"a\", \"cpu\": \"press\"";
        Map<String, String> wrong = Map.ofEntries(Map.entry("", "1 to 500"), Map.entry("1", "steps[0] must be an object"),
                Map.entry("{}", "steps[0].name is missing"), Map.entry("{" + at + "}", "needs read or write"),
                Map.entry("{" + at + ", \"write\": \"MW0\"}", "write and value go together"),
                Map.entry("{" + at + ", \"read\": \"MW0\"}", "read needs equals, min or max"),
                Map.entry("{" + at + ", \"read\": \"MW0\", \"equals\": 1, \"min\": 0}", "equals goes without"),
                Map.entry("{" + at + ", \"read\": \"MW0\", \"equals\": {}}", "a value is a number"),
                Map.entry("{" + at + ", \"read\": \"MW0\", \"equals\": 1, \"within\": \"2m\"}", "out of its range"),
                Map.entry("{" + at + ", \"read\": \"MW0\", \"equals\": 1, \"within\": \"2\"}", "has a unit"),
                Map.entry("{" + at + ", \"read\": \"MW0\", \"equals\": \"x\"}", "not a WORD"),
                Map.entry("{" + at + ", \"read\": \"no\", \"equals\": 1}", "no such name"),
                Map.entry("{" + at + ", \"byName\": true, \"read\": \"x\", \"equals\": 1}", "need a site profile"),
                Map.entry("{\"name\": \"a\", \"cpu\": \"tank\", \"byName\": true, \"read\": \"x\", \"equals\": 1}",
                        "has no variable x"));
        for (Map.Entry<String, String> e : wrong.entrySet()) {
            TestCpu.Run r = cpu.run("checkout", plan(e.getKey()).toString(), "--site", "lab", "--yes");
            assertThat(r.code()).as(e.getKey()).isEqualTo(2);
            assertThat(r.err()).as(e.getKey()).contains(e.getValue());
        }
        String two = "{" + at + ", \"read\": \"MW0\", \"equals\": 0}";
        assertThat(cpu.run("checkout", plan(two + "," + two).toString()).err()).contains("two steps have the name");
        assertThat(cpu.run("checkout", dir.resolve("none.json").toString()).err()).contains("does not exist");
    }

    @Test
    void aSimulatorStartsFromASnapshotOfVariables() throws Exception {
        String all = dir.resolve("all.json").toString();
        assertThat(cpu.run("plus", "snapshot", "--site", "lab", "tank", "--all", "--file", all).code()).isZero();
        TestCpu.Run sim = cpu.run("plus", "sim", "--port", "0", "--for", "50ms", "--from", all);
        assertThat(sim.code()).as(sim.err()).isZero();
        assertThat(sim.err()).doesNotContain("not in the simulated CPU");
        assertThat(cpu.run("plus", "sim", "--from", all, "--var", "a:INT").code()).isEqualTo(2);
        Files.writeString(Path.of(all), "{\"schema\": \"s7comm-cli/snapshot/1\", \"values\": [{\"variable\": \"a.b[1].c\", "
                + "\"type\": \"INT\", \"count\": 1, \"value\": 1}, {\"variable\": \"a.t\", \"type\": \"STRING\", \"count\": 2, "
                + "\"value\": [\"x\", \"y\"]}, {\"variable\": \"a.t.u\", \"type\": \"INT\", \"count\": 1, \"value\": 1}]}");
        assertThat(cpu.run("plus", "sim", "--port", "0", "--for", "50ms", "--from", all).err()).contains(
                "not in the simulated CPU: a.b[1].c", "not in the simulated CPU: a.t.u");
        Files.writeString(Path.of(all), "{\"schema\": \"s7comm-cli/snapshot/1\", \"values\": []}");
        assertThat(cpu.run("plus", "sim", "--from", all).code()).isEqualTo(2);
    }
}
