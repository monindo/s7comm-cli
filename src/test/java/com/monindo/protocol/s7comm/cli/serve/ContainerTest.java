package com.monindo.protocol.s7comm.cli.serve;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The static part of the container image: its recipe, and the configuration files of its test and of the guide. */
class ContainerTest {

    private static final String LABEL = "org.opencontainers.image.";

    private static final Path BASE = Path.of(System.getProperty("s7comm.basedir", "."));

    @TempDir
    Path dir;

    private static String text(String file) throws IOException {
        return Files.readString(BASE.resolve(file), StandardCharsets.UTF_8);
    }

    /** The instructions of the Dockerfile, each on one line, without comments. */
    private static List<String> instructions() throws IOException {
        return text("container/Dockerfile").replaceAll("(?m)^#.*\n", "").replaceAll("\\\\\n\\s*", "").lines()
                .filter(l -> !l.isBlank()).toList();
    }

    private static List<String> all(String instruction) throws IOException {
        return instructions().stream().filter(l -> l.startsWith(instruction + " "))
                .map(l -> l.substring(instruction.length() + 1)).toList();
    }

    @Test
    void theBaseImageIsPinnedAndTheBuildDownloadsNothingElse() throws IOException {
        assertThat(all("FROM")).singleElement().asString()
                .matches("eclipse-temurin:21-jre-noble@sha256:[0-9a-f]{64}");
        assertThat(all("COPY")).containsExactly("--chmod=0644 s7.jar /opt/s7/s7.jar");
        assertThat(all("ADD")).isEmpty();
        // A "# syntax=" line downloads a builder.
        assertThat(text("container/Dockerfile")).doesNotContain("apt-get", "curl", "wget", "syntax=");
    }

    @Test
    void theImageKeepsItsInterface() throws IOException {
        assertThat(all("USER")).containsExactly("10001:10001");
        assertThat(all("ENTRYPOINT")).containsExactly("[\"s7\"]");
        assertThat(all("CMD")).containsExactly("[\"serve\", \"/etc/s7/serve.json\"]");
        assertThat(all("EXPOSE")).containsExactly("102/tcp");
        assertThat(all("ENV")).containsExactly("S7_CONFIG_DIR=/etc/s7 S7_STATE_DIR=/var/lib/s7");
        assertThat(all("ARG")).containsExactly("VERSION=dev", "REVISION=unknown", "CREATED=1970-01-01T00:00:00Z");
        assertThat(all("HEALTHCHECK")).isEmpty();
        assertThat(all("RUN")).singleElement().asString().contains("exec java -jar /opt/s7/s7.jar \"$@\"");
    }

    @Test
    void theLabelsAreComplete() throws IOException {
        assertThat(all("LABEL")).singleElement().asString().isEqualTo(String.join(" ",
                LABEL + "title=\"s7comm-cli\"",
                LABEL + "description=\"Read, write and simulate SIMATIC S7 CPUs\"",
                LABEL + "vendor=\"Monindo\"",
                LABEL + "licenses=\"AGPL-3.0-only\"",
                LABEL + "source=\"https://github.com/monindo/s7comm-cli\"",
                LABEL + "version=\"$VERSION\"",
                LABEL + "revision=\"$REVISION\"",
                LABEL + "created=\"$CREATED\"",
                LABEL + "base.name=\"docker.io/library/eclipse-temurin:21-jre-noble\""));
    }

    @Test
    void theFilesOfTheSmokeTestAcceptNoWriter() throws IOException {
        for (String file : List.of("serve.json", "reload.json")) {
            ServeConfig c = ServeConfig.load(BASE.resolve("container/smoke").resolve(file));
            assertThat(c.writeFrom()).as(file).isEmpty();
            assertThat(c.values()).as(file).anyMatch(ServeConfig.Item::writable);
        }
    }

    @Test
    void theExampleOfTheGuideIsAValidFile() throws IOException {
        String guide = text("docs/how-to/run-serve-as-a-service.md");
        int start = guide.indexOf("```json\n", guide.indexOf("## Run it in a container")) + "```json\n".length();
        Path file = dir.resolve("serve.json");
        Files.writeString(file, guide.substring(start, guide.indexOf("```", start)), StandardCharsets.UTF_8);
        ServeConfig c = ServeConfig.load(file);
        assertThat(c.bind().getAddress().isAnyLocalAddress()).isTrue();
        assertThat(c.stateDir().map(Path::toString)).contains("/var/lib/s7");
        assertThat(c.writeFrom()).isEmpty();
        assertThat(guide).contains("--read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges");
    }
}
