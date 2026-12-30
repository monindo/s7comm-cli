package com.monindo.protocol.s7comm.cli.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.json.JsonReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the page keeps from one start to the next. */
class MemoryTest {

    @TempDir
    private Path dir;
    private final List<String> trace = new ArrayList<>();

    private Memory memory() {
        return new Memory(dir, Clock.systemUTC(), trace::add);
    }

    private String file() throws IOException {
        return Files.readString(dir.resolve("ui.json"));
    }

    @Test
    void theChoicesStayAndTheFileIsPrivate() throws Exception {
        Memory m = memory();
        assertThat(m.set("theme", "dark")).isTrue();
        assertThat(m.set("help", true)).isTrue();
        assertThat(m.set("live", "5s")).isTrue();
        m.site("lab");
        assertThat(m.place("lab", "#/device/press/values")).isTrue();
        m.site("plant");
        m.site("lab");
        assertThat(m.device(Map.of("host", "192.0.2.10", "port", 1102L, "slot", 2L))).isTrue();
        assertThat(memory().json()).containsEntry("theme", "dark").containsEntry("help", true).containsEntry("live", "5s")
                .containsEntry("lastSite", "lab");
        List<?> recent = (List<?>) memory().json().get("recent");
        assertThat(recent).hasSize(3);
        assertThat(recent.get(1).toString()).contains("lab", "#/device/press/values");
        assertThat(new ArrayList<>(JsonReader.readObject(file()).keySet())).startsWith("schema");
        if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("ui.json")))).isEqualTo("rw-------");
        }
        for (int i = 0; i < 12; i++) {
            m.site("s" + i);
        }
        assertThat((List<?>) m.json().get("recent")).hasSize(Memory.RECENT);
        m.forget();
        assertThat(file()).contains("dark").doesNotContain("lab", "192.0.2.10", "s11");
        assertThat(trace).isEmpty();
    }

    @Test
    void onlyKnownKeysWithValidValuesComeInAndOut() throws Exception {
        Memory m = memory();
        assertThat(m.set("theme", "pink")).isFalse();
        assertThat(m.set("live", "1ms")).isFalse();
        assertThat(m.set("password", "x")).isFalse();
        assertThat(m.set("lastSite", "x")).isFalse();
        assertThat(m.place("lab", "javascript:alert(1)")).isFalse();
        assertThat(m.place(null, "#/site")).isFalse();
        assertThat(m.device(Map.of("site", "x"))).isFalse();
        assertThat(m.device("x")).isFalse();
        assertThat(m.device(Map.of("host", "a\nb"))).isFalse();
        assertThat(m.device(Map.of("host", "h", "certificate", "c0ffee", "user", "me", "publicKey", "k", "port", "1x"))).isTrue();
        assertThat(file()).contains("\"h\"").doesNotContain("c0ffee", "me\"", "publicKey", "1x");
        Files.writeString(dir.resolve("ui.json"), """
                {"schema": "s7-ui-memory/1", "theme": 3, "help": "yes", "lastSite": "../x", "token": "secret", "recent":
                 [{"site": "ok", "at": "2026-12-28T10:00:00Z", "certificate": "secret"}, {"site": "late", "at": "x"}, 5]}
                """);
        assertThat(memory().json().toString()).contains("ok").doesNotContain("secret", "late", "../x", "yes");
    }

    @Test
    void aFileThatIsNotValidCountsAsEmptyAndThePageSaysItOnce() throws Exception {
        for (String text : List.of("{", "[]", "{\"schema\": \"other/1\", \"theme\": \"dark\"}",
                "{\"schema\": \"s7-ui-memory/1\", \"theme\": \"dark\", \"x\": \"" + "x".repeat(1 << 20) + "\"}")) {
            Files.writeString(dir.resolve("ui.json"), text);
            trace.clear();
            Memory m = memory();
            assertThat(trace).singleElement().asString().contains("not valid");
            assertThat(m.json()).containsEntry("invalid", true).doesNotContainKey("theme");
            assertThat(m.json()).containsEntry("invalid", false);
            assertThat(m.set("theme", "light")).isTrue();
            assertThat(memory().json()).containsEntry("theme", "light").containsEntry("invalid", false);
        }
    }

    @Test
    void aDirectoryThatRefusesTheFileStopsNothing() throws Exception {
        Files.createDirectory(dir.resolve("ui.json"));
        Files.createFile(dir.resolve("ui.json").resolve("x"));
        Memory m = memory();
        assertThat(m.set("theme", "dark")).isTrue();
        assertThat(trace).anyMatch(t -> t.contains("not kept"));
    }
}
