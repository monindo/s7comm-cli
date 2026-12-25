package com.monindo.protocol.s7comm.cli.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.Console;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DirsTest {

    private static final Path HOME = Path.of("/home/me");

    private static Dirs dirs(String system, Map<String, String> env) {
        PrintWriter none = new PrintWriter(Writer.nullWriter());
        return Dirs.of(Console.of(none, none, false, q -> Optional.empty(), InputStream::nullInputStream, env), HOME,
                system);
    }

    @Test
    void eachSystemHasItsDirectories() {
        assertThat(dirs("Linux", Map.of()).sites()).isEqualTo(HOME.resolve(".config/s7/sites"));
        assertThat(dirs("Linux", Map.of()).audit()).isEqualTo(HOME.resolve(".local/state/s7/audit.jsonl"));
        assertThat(dirs("Linux", Map.of("XDG_STATE_HOME", "/s", "XDG_CONFIG_HOME", "relative")))
                .isEqualTo(new Dirs(HOME.resolve(".config/s7"), Path.of("/s/s7")));
        assertThat(dirs("Mac OS X", Map.of()).config()).isEqualTo(HOME.resolve("Library/Application Support/s7"));
        assertThat(dirs("Windows 11", Map.of()).state()).isEqualTo(HOME.resolve("AppData/Local/s7/state"));
        assertThat(dirs("Linux", Map.of("S7_CONFIG_DIR", "/c", "S7_STATE_DIR", "/t")))
                .isEqualTo(new Dirs(Path.of("/c"), Path.of("/t")));
    }
}
