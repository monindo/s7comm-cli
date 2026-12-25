package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The audit trail: JSON lines. At {@link Limits#AUDIT_OCTETS} the file {@code audit.jsonl} becomes {@code audit.1.jsonl},
 * and a new file starts. {@link Limits#AUDIT_FILES} old files stay.
 */
final class AuditTrail {

    /** The schema of each line. */
    static final String SCHEMA = "s7comm-cli/audit/1";
    private static final long MAX_OCTETS = 64L << 20;

    private AuditTrail() {
    }

    /** The first members of a line. */
    static Map<String, Object> line(Console console, String via) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("schema", SCHEMA);
        line.put("time", Instant.now().toString());
        line.put("session", console.session());
        line.put("via", via);
        return line;
    }

    /** The name of an old file; 1 is the newest. */
    static Path old(Path file, int n) {
        String name = String.valueOf(file.getFileName());
        int dot = name.lastIndexOf('.');
        return file.resolveSibling(dot < 1 ? name + "." + n : name.substring(0, dot) + "." + n + name.substring(dot));
    }

    /** Adds a line, and sends it to the disk. */
    static void append(Path file, Map<String, Object> line) throws IOException {
        append(file, line, Limits.AUDIT_OCTETS);
    }

    static synchronized void append(Path file, Map<String, Object> line, long most) throws IOException {
        SecureFiles.directories(file.toAbsolutePath().resolveSibling("."));
        byte[] octets = (Json.write(line, false) + "\n").getBytes(StandardCharsets.UTF_8);
        if (Files.isRegularFile(file) && Files.size(file) > 0 && Files.size(file) + octets.length > most) {
            for (int i = Limits.AUDIT_FILES; i >= 1; i--) {
                Path from = i == 1 ? file : old(file, i - 1);
                if (Files.exists(from)) {
                    Files.move(from, old(file, i), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        try (FileChannel out = FileChannel.open(file, Set.of(StandardOpenOption.CREATE, StandardOpenOption.APPEND),
                SecureFiles.fileAttributes(file))) {
            ByteBuffer b = ByteBuffer.wrap(octets);
            while (b.hasRemaining()) {
                out.write(b);
            }
            out.force(false);
        }
    }

    /** The lines of the newest old file and of the current one, oldest first. A line that a crash cut is left out. */
    static List<Map<String, Object>> read(Path file) {
        List<Map<String, Object>> lines = one(old(file, 1));
        lines.addAll(one(file));
        return lines;
    }

    private static List<Map<String, Object>> one(Path file) {
        List<Map<String, Object>> lines = new ArrayList<>();
        if (!Files.exists(file)) {
            return lines;
        }
        try {
            for (String line : SecureFiles.read(file, MAX_OCTETS).split("\n")) {
                try {
                    Map<String, Object> m = JsonReader.readObject(line);
                    if (SCHEMA.equals(m.get("schema"))) {
                        lines.add(m);
                    }
                } catch (JsonException e) {
                    continue;
                }
            }
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "the audit file " + Text.oneLine(file.toString())
                    + " cannot be read: " + SecureFiles.reason(e));
        }
        return lines;
    }

    static String text(Map<String, Object> line, String key) {
        return line.get(key) == null ? "" : String.valueOf(line.get(key));
    }
}
