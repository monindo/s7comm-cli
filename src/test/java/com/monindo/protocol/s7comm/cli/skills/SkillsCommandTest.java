package com.monindo.protocol.s7comm.cli.skills;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.TestCpu;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillsCommandTest {

    @TempDir
    Path dir;

    private final String before = System.getProperty("user.dir");
    private Path project;

    @BeforeEach
    void makeAProject() throws Exception {
        project = Files.createDirectories(dir.resolve("project"));
        Files.createDirectories(project.resolve(".git"));
        Files.createDirectories(project.resolve("src"));
    }

    private TestCpu site() throws Exception {
        System.setProperty("user.dir", project.resolve("src").toString());
        TestCpu cpu = new TestCpu(dir.resolve("site"));
        cpu.env.put("HOME", dir.resolve("home").toString());
        return cpu;
    }

    @AfterEach
    void directory() {
        System.setProperty("user.dir", before);
    }

    private static Map<String, String> results(TestCpu.Run r) throws Exception {
        Map<String, String> out = new java.util.TreeMap<>();
        for (Object t : (List<?>) JsonReader.readObject(r.out()).get("targets")) {
            for (Object f : (List<?>) ((Map<?, ?>) t).get("files")) {
                Map<?, ?> m = (Map<?, ?>) f;
                out.put((String) m.get("path"), (String) m.get("result"));
            }
        }
        return out;
    }

    @Test
    void installUpdateAndRemoveKeepTheChangesOfTheUser() throws Exception {
        Path skills = project.resolve(".claude/skills");
        Path skillMd = skills.resolve("s7-cli/SKILL.md");
        try (TestCpu site = site()) {
            TestCpu.Run r = site.run("skills", "install", "--agent", "claude");
            assertThat(r.code()).as(r.err()).isZero();
            assertThat(skillMd).isRegularFile();
            assertThat(skills.resolve(".s7-skills.json")).isRegularFile();

            Files.writeString(skillMd, "my own text\n", StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
            r = site.run("skills", "update");
            assertThat(r.code()).isEqualTo(6);
            assertThat(r.err()).contains("--force");
            assertThat(results(r)).containsEntry("s7-cli/SKILL.md", "kept-changed")
                    .containsEntry("s7-cli/references/addresses.md", "unchanged");
            assertThat(Files.readString(skillMd)).endsWith("my own text\n");
            assertThat(site.run("skills", "update").code()).as("still changed").isEqualTo(6);

            r = site.run("skills", "remove");
            assertThat(r.code()).isEqualTo(6);
            assertThat(results(r)).containsEntry("s7-cli/SKILL.md", "kept-changed")
                    .containsEntry("s7-cli/references/addresses.md", "removed");
            assertThat(skillMd).isRegularFile();
            assertThat(skills.resolve("s7-cli/references")).doesNotExist();
            assertThat(skills.resolve("s7-troubleshoot")).doesNotExist();
            assertThat(Files.readString(skills.resolve(".s7-skills.json"))).contains("s7-cli/SKILL.md")
                    .doesNotContain("addresses.md");

            r = site.run("skills", "remove", "--force");
            assertThat(r.code()).isZero();
            assertThat(skills.resolve("s7-cli")).doesNotExist();
            assertThat(skills.resolve(".s7-skills.json")).doesNotExist();
            assertThat(site.run("skills", "remove").code()).isEqualTo(2);
            assertThat(site.run("skills", "update", "--agent", "claude").code()).isEqualTo(2);
        }
    }

    @Test
    void updateReplacesWhatTheUserDidNotChangeAndRemovesOldFiles() throws Exception {
        Path skills = project.resolve(".agents/skills");
        try (TestCpu site = site()) {
            assertThat(site.run("skills", "install", "--agent", "generic", "s7-cli").code()).isZero();
            assertThat(skills.resolve("s7-troubleshoot")).doesNotExist();
            Path old = skills.resolve("s7-cli/references/old.md");
            Files.writeString(old, "old page\n");
            Path units = skills.resolve("s7-cli/references/addresses.md");
            Files.writeString(units, "names of an old version\n");
            Path manifest = skills.resolve(".s7-skills.json");
            String text = Files.readString(manifest);
            String unitsSum = SkillFile.sha256(Files.readAllBytes(units));
            text = text.replaceFirst("(\"path\": \"s7-cli/references/addresses.md\",\\s*\"sha256\": \")[0-9a-f]{64}",
                    "$1" + unitsSum);
            text = text.replace("\"files\": [", "\"files\": [\n    {\"path\": \"s7-cli/references/old.md\", "
                    + "\"sha256\": \"" + SkillFile.sha256(Files.readAllBytes(old)) + "\"},");
            Files.writeString(manifest, text);

            TestCpu.Run r = site.run("skills", "update", "--agent", "generic");
            assertThat(r.code()).as(r.err()).isZero();
            assertThat(results(r)).containsEntry("s7-cli/references/addresses.md", "replaced")
                    .containsEntry("s7-cli/references/old.md", "removed");
            assertThat(old).doesNotExist();
            assertThat(Files.readString(units)).contains("Timer, counter");
            assertThat(skills.resolve("s7-troubleshoot")).doesNotExist();
        }
    }

    @Test
    void autoFindsTheAgentsAndAsks() throws Exception {
        try (TestCpu site = site()) {
            assertThat(site.run("skills", "install").code()).as("no agent found").isEqualTo(2);
            Files.createDirectories(project.resolve(".claude"));
            Files.createDirectories(project.resolve(".github"));
            TestCpu.Run r = site.run("skills", "install");
            assertThat(r.code()).as("no terminal").isEqualTo(2);
            assertThat(r.err()).contains("--agent claude", "--yes");

            r = site.onTerminal(false, "skills", "install");
            assertThat(r.code()).isEqualTo(5);
            assertThat(r.err().lines().filter(l -> l.startsWith("Install the skills"))).hasSize(2);

            r = site.onTerminal(true, "skills", "install");
            assertThat(r.code()).as(r.err()).isZero();
            assertThat(r.out()).contains("written", "s7-serve/SKILL.md");
            assertThat(project.resolve(".claude/skills/s7-cli/SKILL.md")).isRegularFile();
            assertThat(project.resolve(".agents/skills/s7-cli/SKILL.md")).isRegularFile();

            r = site.run("skills", "list");
            Map<String, Object> list = JsonReader.readObject(r.out());
            assertThat((List<?>) list.get("installed")).hasSize(2);
            assertThat((List<?>) list.get("skills")).hasSize(6);
            assertThat(site.onTerminal(true, "skills", "list").err()).contains("agent=claude", "s7-troubleshoot");
            assertThat(site.run("skills", "remove", "--yes").code()).isZero();
            assertThat(project.resolve(".agents/skills/s7-cli")).doesNotExist();
        }
    }

    @Test
    void aDryRunWritesNothing() throws Exception {
        try (TestCpu site = site()) {
            TestCpu.Run r = site.run("skills", "install", "--agent", "claude", "--dry-run");
            assertThat(r.code()).isZero();
            assertThat(JsonReader.readObject(r.out())).containsEntry("dryRun", true);
            assertThat(results(r)).containsEntry("s7-cli/SKILL.md", "written");
            assertThat(project.resolve(".claude")).doesNotExist();
            assertThat(r.err()).contains("nothing changed");
            assertThat(site.run("skills", "install", "--agent", "claude").code()).isZero();
            assertThat(results(site.run("skills", "remove", "--dry-run"))).containsEntry("s7-cli/SKILL.md",
                    "removed");
            assertThat(project.resolve(".claude/skills/s7-cli/SKILL.md")).isRegularFile();
        }
    }

    @Test
    void theDirectoryScopeAndNamesAreChecked() throws Exception {
        try (TestCpu site = site()) {
            TestCpu.Run r = site.run("skills", "install", "--dir", "custom");
            assertThat(r.code()).as(r.err()).isZero();
            assertThat(project.resolve("src/custom/s7-cli/SKILL.md")).isRegularFile();
            assertThat(site.run("skills", "remove", "--dir", "custom").code()).isZero();
            r = site.run("skills", "install", "--scope", "user", "--agent", "generic");
            assertThat(r.code()).as(r.err()).isZero();
            assertThat(dir.resolve("home").resolve(".agents/skills/s7-troubleshoot/SKILL.md")).isRegularFile();
            assertThat(site.run("skills", "update", "--scope", "user").code()).isZero();
            for (String[] args : List.of(new String[] {"skills", "install", "--dir", "x", "--agent", "claude"},
                    new String[] {"skills", "install", "--scope", "other", "--agent", "claude"},
                    new String[] {"skills", "install", "--agent", "other"},
                    new String[] {"skills", "install", "s7-other", "--agent", "claude"},
                    new String[] {"skills", "update"},
                    new String[] {"skills", "show", "s7-other"},
                    new String[] {"skills", "show", "s7-cli", "references/none.md"},
                    new String[] {"skills"})) {
                assertThat(site.run(args).code()).as(String.join(" ", args)).isEqualTo(2);
            }
            assertThat(site.run("skills", "show", "s7-cli").out()).startsWith("---\nname: s7-cli\n");
            assertThat(site.run("skills", "show", "s7-cli", "references/addresses.md").out())
                    .contains("Timer, counter");
        }
    }

    @Test
    void filesThatS7DidNotInstallAreKept() throws Exception {
        Path mine = Files.createDirectories(project.resolve(".claude/skills/s7-cli")).resolve("SKILL.md");
        Files.writeString(mine, "---\nname: s7-cli\ndescription: mine\n---\n");
        try (TestCpu site = site()) {
            TestCpu.Run r = site.run("skills", "install", "--agent", "claude");
            assertThat(r.code()).isEqualTo(6);
            assertThat(results(r)).containsEntry("s7-cli/SKILL.md", "kept-not-ours");
            assertThat(Files.readString(mine)).contains("description: mine");
            assertThat(Files.readString(project.resolve(".claude/skills/.s7-skills.json")))
                    .doesNotContain("s7-cli/SKILL.md");
            r = site.run("skills", "remove");
            assertThat(r.code()).isZero();
            assertThat(mine).isRegularFile();
            assertThat(site.run("skills", "install", "--agent", "claude", "--force").code()).isZero();
            assertThat(Files.readString(mine)).contains("name: s7-cli", "license: MIT-0");
        }
    }

    @Test
    void anUnsafeManifestOrALinkIsRefused() throws Exception {
        Path skills = Files.createDirectories(project.resolve(".claude/skills"));
        try (TestCpu site = site()) {
            for (String path : List.of("../../outside.txt", "/etc/passwd", "other/SKILL.md", "s7-cli/../x",
                    "s7-cli/.hidden", "s7--x/SKILL.md")) {
                Files.writeString(skills.resolve(".s7-skills.json"), "{\"schema\": \"s7comm-cli/skills-manifest/1\","
                        + " \"version\": \"1\", \"files\": [{\"path\": \"" + path + "\", \"sha256\": \""
                        + "0".repeat(64) + "\"}]}");
                TestCpu.Run r = site.run("skills", "remove", "--agent", "claude");
                assertThat(r.code()).as(path).isEqualTo(2);
                assertThat(r.err()).contains("not a valid manifest");
            }
            for (String bad : List.of("{", "[]", "{\"schema\": \"other\"}",
                    "{\"schema\": \"s7comm-cli/skills-manifest/1\", \"version\": \"a b\", \"files\": []}",
                    "{\"schema\": \"s7comm-cli/skills-manifest/1\", \"version\": \"1\", \"files\": [{\"path\": "
                            + "\"s7-cli/SKILL.md\", \"sha256\": \"xyz\"}]}")) {
                Files.writeString(skills.resolve(".s7-skills.json"), bad);
                assertThat(site.run("skills", "update", "--agent", "claude").code()).as(bad).isEqualTo(2);
            }
            Files.delete(skills.resolve(".s7-skills.json"));
            Path elsewhere = Files.createDirectories(dir.resolve("elsewhere"));
            try {
                Files.createSymbolicLink(skills.resolve("s7-cli"), elsewhere);
            } catch (UnsupportedOperationException | java.io.IOException e) {
                Assumptions.abort("no symbolic links here");
            }
            TestCpu.Run r = site.run("skills", "install", "--agent", "claude");
            assertThat(r.code()).isEqualTo(2);
            assertThat(r.err()).contains("symbolic link");
            try (var s = Files.list(elsewhere)) {
                assertThat(s.count()).isZero();
            }
        }
    }
}
