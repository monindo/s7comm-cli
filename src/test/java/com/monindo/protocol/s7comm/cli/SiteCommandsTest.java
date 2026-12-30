package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SiteWriter;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The subcommands of {@code s7 site}, and the default site. */
class SiteCommandsTest {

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

    private Path file(String site) {
        return dir.resolve("config").resolve("sites").resolve(site + ".json");
    }

    private Map<String, Object> read(String site) throws Exception {
        return JsonReader.readObject(Files.readString(file(site)));
    }

    @Test
    void aProfileIsMadeChangedAndDeleted() throws Exception {
        TestCpu.Run add = cpu.run("site", "add", "plant", "--description", "Line 3", "--timeout", "4s", "--anomaly-reports", "--cpu",
                "press=192.0.2.10 port=1102 slot=2 tsaps=03.00,02.00 user=op", "--cpu", "tank=plc.example");
        assertThat(add.err()).isEmpty();
        assertThat(add.code()).isZero();
        assertThat(read("plant")).containsEntry("schema", "s7comm-site/1").containsEntry("timeout", "4s")
                .containsEntry("anomalyReports", true);
        assertThat(cpu.run("site", "show", "plant").out()).contains("Line 3", "192.0.2.10", "1102", "03.00,02.00", "plc.example");
        if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file("plant")))).isEqualTo("rw-------");
        }

        assertThat(cpu.run("site", "add", "plant").err()).contains("exists", "--replace");
        assertThat(cpu.run("site", "set", "plant", "--timeout", "", "--no-anomaly-reports", "--cpu", "press=192.0.2.11 slot=",
                "--remove-cpu", "tank").code()).isZero();
        assertThat(read("plant")).doesNotContainKey("timeout").containsEntry("anomalyReports", false);
        assertThat(read("plant").get("cpus")).asString().contains("192.0.2.11", "port=1102").doesNotContain("slot", "tank");

        assertThat(cpu.run("site", "remove", "plant").code()).isEqualTo(ExitCode.USAGE.code());
        assertThat(cpu.onTerminal(false, "site", "remove", "plant").code()).isEqualTo(ExitCode.REFUSED.code());
        assertThat(file("plant")).exists();
        assertThat(cpu.onTerminal(false, "site", "add", "plant", "--replace").err()).contains("Replace", file("plant").toString());
        assertThat(cpu.run("site", "add", "plant", "--replace", "--yes").out()).contains("replaced");
        assertThat(cpu.run("site", "remove", "plant", "--yes").code()).isZero();
        assertThat(file("plant")).doesNotExist();
    }

    @Test
    void aChangeKeepsTheRestOfTheFile() throws Exception {
        cpu.profile(", \"mcp\": {\"writable\": [\"press counter\"]}");
        Map<String, Object> before = read("lab");
        assertThat(cpu.run("site", "set", "lab", "--description", "é \"x\"").code()).isZero();
        Map<String, Object> after = read("lab");
        assertThat(after.remove("description")).isEqualTo("é \"x\"");
        assertThat(after).isEqualTo(before);
        assertThat(new ArrayList<>(after.keySet())).isEqualTo(new ArrayList<>(before.keySet()));
        // What an agent may write needs its CPU: the change would break the profile, so that nothing changes.
        String text = Files.readString(file("lab"));
        assertThat(cpu.run("site", "set", "lab", "--remove-cpu", "press").err()).contains("nothing was saved", "mcp.writable");
        assertThat(Files.readString(file("lab"))).isEqualTo(text);
    }

    @Test
    void aMistakeChangesNothing() throws Exception {
        for (String[] args : List.of(new String[] {"add", "../x"}, new String[] {"add", "a/b"}, new String[] {"add", "1"},
                new String[] {"add", "p", "--timeout", "1h"}, new String[] {"add", "p", "--description", "a\nb"},
                new String[] {"add", "p", "--cpu", "x"}, new String[] {"add", "p", "--cpu", "x= port=1"},
                new String[] {"add", "p", "--cpu", "x=h port=70000"}, new String[] {"add", "p", "--cpu", "x=h port=a"},
                new String[] {"add", "p", "--cpu", "x=h certificate=00"}, new String[] {"add", "p", "--cpu", "x=h tsaps=1"},
                new String[] {"add", "p", "--cpu", "x=h type=q"}, new String[] {"add", "p", "--cpu", "x=h timeout=9"},
                new String[] {"add", "p", "--cpu", "x=h", "--cpu", "x=i"}, new String[] {"add", "p", "--cpu", "1.2.3.4=h"},
                new String[] {"set", "p", "--description", "x"}, new String[] {"use"}, new String[] {"use", "p"},
                new String[] {"use", "p", "--none"}, new String[] {"remove", "p", "--yes"})) {
            List<String> all = new ArrayList<>(List.of("site"));
            all.addAll(List.of(args));
            assertThat(cpu.run(all.toArray(String[]::new)).code()).as(all.toString()).isEqualTo(ExitCode.USAGE.code());
        }
        assertThat(file("p")).doesNotExist();
        cpu.profile("");
        assertThat(cpu.run("site", "set", "lab").err()).contains("nothing to change");
        assertThat(cpu.run("site", "set", "lab", "--remove-cpu", "none").err()).contains("no CPU");
    }

    @Test
    void aReadOnlyProfileDoesNotChange() throws Exception {
        cpu.profile("");
        assertThat(cpu.run("site", "set", "lab", "--read-only").code()).isZero();
        String text = Files.readString(file("lab"));
        assertThat(cpu.run("site", "set", "lab", "--description", "x").code()).isEqualTo(ExitCode.REFUSED.code());
        assertThat(cpu.run("site", "add", "lab", "--replace", "--yes").code()).isEqualTo(ExitCode.REFUSED.code());
        assertThat(cpu.run("site", "remove", "lab", "--yes").err()).contains("read-only", "lab.json");
        assertThat(Files.readString(file("lab"))).isEqualTo(text);
        assertThat(cpu.run("write", "press", "counter", "9", "--yes", "--site", "lab").code()).isEqualTo(ExitCode.REFUSED.code());
        assertThat(cpu.counter()).isEqualTo(7);
    }

    @Test
    void theDefaultSiteIsForAPersonOnly() throws Exception {
        cpu.profile(", \"mcp\": {\"writable\": [\"press counter\"]}, \"timeout\": \"4s\"");
        assertThat(cpu.run("read", "press", "counter").code()).isNotZero();
        assertThat(cpu.run("site", "use", "lab").code()).isZero();
        assertThat(cpu.run("read", "press", "counter").out()).contains("7");
        assertThat(cpu.run("site", "list").out()).contains("\"default\": \"lab\"");
        assertThat(cpu.onTerminal(true, "site", "list").out()).contains("lab", "default");
        // An agent gets the sites of its own command line only: the default site gives it no right.
        TestCpu.Run agent = cpu.run("mcp", "--allow-write");
        assertThat(agent.code()).isEqualTo(ExitCode.USAGE.code());
        assertThat(agent.err()).contains("--allow-write needs a site profile");
        assertThat(cpu.run("mcp").err()).contains("ready").doesNotContain("site lab");
        assertThat(cpu.run("mcp", "--allow-write", "--site", "lab").err()).contains("site lab");

        assertThat(cpu.run("site", "use", "--none").code()).isZero();
        assertThat(cpu.run("read", "press", "counter").code()).isNotZero();
        cpu.run("site", "use", "lab");
        Files.delete(file("lab"));
        assertThat(cpu.run("read", "press", "counter").err()).contains("the default site", "site use --none");
        Files.writeString(dir.resolve("config").resolve("default-site.json"), "{\"schema\":\"s7comm-default-site/1\",\"site\":\"../x\"}");
        assertThat(cpu.run("read", "press", "counter").err()).contains("the default site", "site use --none");
        assertThat(cpu.run("site", "list").code()).isZero();
        assertThat(cpu.run("site", "use", "--none").code()).isZero();
        assertThat(cpu.cpu("read", "DB1.DBW0:INT").code()).isZero();
    }

    @Test
    void theDefaultSiteEndsWithItsProfile() throws Exception {
        cpu.profile("");
        cpu.run("site", "use", "lab");
        assertThat(cpu.run("site", "remove", "lab", "--yes").err()).contains("no default site");
        assertThat(dir.resolve("config").resolve("default-site.json")).doesNotExist();
    }

    @Test
    void aProfileNamedAsASubcommandStaysInReach() throws Exception {
        cpu.profile("");
        Files.copy(file("lab"), file("list"));
        assertThat(cpu.run("site", "show", "list").out()).contains("\"site\": \"list\"", "press");
        assertThat(cpu.run("site", "lab").out()).contains("press");
        assertThat(cpu.run("site", "--list").out()).contains("\"sites\"", "lab", "list");
        Files.writeString(file("bad"), "{");
        assertThat(cpu.run("site", "list").out()).contains("\"error\"");
        assertThat(cpu.onTerminal(true, "site").out()).contains("not valid");
    }

    @Test
    void aLinkStaysALink() throws Exception {
        cpu.profile("");
        Path real = Files.move(file("lab"), dir.resolve("shared.json"));
        Files.createSymbolicLink(file("lab"), real);
        assertThat(cpu.run("site", "set", "lab", "--description", "x").code()).isZero();
        assertThat(file("lab")).isSymbolicLink();
        assertThat(Files.readString(real)).contains("description");
    }

    @Test
    void twoWritersLoseNothing() throws Exception {
        cpu.profile("");
        Dirs dirs = new Dirs(dir.resolve("config"), dir.resolve("state"));
        try (ExecutorService two = Executors.newFixedThreadPool(2)) {
            List<Future<?>> all = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                String name = "c" + i;
                all.add(two.submit(() -> SiteWriter.save(dirs, "lab", SiteWriter.Mode.CHANGE, m -> SiteWriter.object(
                        SiteWriter.object(m, "cpus"), name).put("host", "192.0.2.1"))));
            }
            for (Future<?> f : all) {
                f.get();
            }
        }
        assertThat((Map<?, ?>) read("lab").get("cpus")).hasSize(21);
    }

    @Test
    void theSettingsOfTheProfileCount() throws Exception {
        cpu.profile(", \"timeout\": \"70ms\", \"description\": \"x\"");
        assertThat(cpu.run("site", "lab").out()).contains("\"timeout\": \"70ms\"");
        cpu.profile(", \"timeout\": \"10ms\"");
        assertThat(cpu.run("site", "lab").err()).contains("timeout must be 50ms to 1m");
        cpu.profile(", \"description\": \"" + "x".repeat(201) + "\"");
        assertThat(cpu.run("site", "lab").err()).contains("description must be one line");
    }
}
