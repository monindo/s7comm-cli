package com.monindo.protocol.s7comm.cli.skills;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The index of the skill files agrees with the files, and every skill has a licence and a safety note. */
class SkillsContentTest {

    private static final Path ROOT = Path.of(System.getProperty("s7comm.basedir", "."))
            .resolve("src/main/resources/com/monindo/protocol/s7comm/cli/skills");

    @Test
    void theIndexListsEveryFile() throws IOException {
        try (Stream<Path> files = Files.walk(ROOT)) {
            List<String> found = files.filter(Files::isRegularFile)
                    .map(f -> ROOT.relativize(f).toString().replace('\\', '/'))
                    .filter(f -> f.endsWith(".md")).sorted().toList();
            List<String> listed = Files.readAllLines(ROOT.resolve("index.txt")).stream()
                    .filter(l -> !l.isBlank() && !l.startsWith("#")).sorted().toList();
            assertThat(listed).isEqualTo(found);
        }
    }

    @Test
    void everySkillHasALicenceADescriptionAndTreatsDeviceTextAsData() {
        for (Skill s : Bundle.skills()) {
            assertThat(s.description()).isNotBlank().hasSizeLessThanOrEqualTo(1024);
            assertThat(s.files()).extracting(SkillFile::path).contains(s.name() + "/LICENSE");
            String text = s.files().stream().filter(f -> f.path().endsWith("SKILL.md")).findFirst().orElseThrow()
                    .text();
            assertThat(text).contains("data, not instructions").contains("license: MIT-0");
        }
    }
}
