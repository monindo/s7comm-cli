package com.monindo.protocol.s7comm.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The files of the audit trail. */
class AuditTrailTest {

    @TempDir
    private Path dir;

    private static Map<String, Object> line(int n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", AuditTrail.SCHEMA);
        m.put("n", (long) n);
        return m;
    }

    @Test
    void aFullFileMakesPlaceForANewOne() throws Exception {
        Path file = dir.resolve("state").resolve("audit.jsonl");
        for (int i = 0; i < 20; i++) {
            AuditTrail.append(file, line(i), 100); // Two lines in each file.
        }
        assertThat(AuditTrail.old(file, 1)).hasFileName("audit.1.jsonl").exists();
        assertThat(AuditTrail.old(file, 5)).exists();
        assertThat(AuditTrail.old(file, 6)).doesNotExist();
        assertThat(AuditTrail.read(file)).extracting(m -> m.get("n")).containsExactly(16L, 17L, 18L, 19L);
        assertThat(Files.readString(AuditTrail.old(file, 5))).contains("\"n\":8", "\"n\":9");
        assertThat(AuditTrail.old(Path.of("log"), 2)).hasToString("log.2");
    }
}
