package com.monindo.protocol.s7comm.cli.skills;

import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The manifest {@value #FILE} of a skills directory: the version of the CLI that wrote it, and the path and SHA-256
 * of each file that it installed. Immutable.
 *
 * <p>A manifest is read as untrusted data: a cloned repository can hold one. It is bounded, and each path must name a
 * file under a {@code s7-*} skill directory, one or two levels down, with no {@code ..} and no hidden name.
 *
 * @param version the version of the CLI that wrote the manifest
 * @param files the files, in order
 */
public record Manifest(String version, List<Entry> files) {

    /** The name of the manifest file. */
    public static final String FILE = ".s7-skills.json";
    /** The schema of the manifest. */
    public static final String SCHEMA = "s7comm-cli/skills-manifest/1";

    private static final int MAX_BYTES = 256 * 1024;
    private static final int MAX_FILES = 1000;
    private static final Pattern PATH = Pattern.compile(
            "s7-[a-z0-9]{1,32}(-[a-z0-9]{1,32}){0,6}(/[A-Za-z0-9_-][A-Za-z0-9_.-]{0,63}){1,2}");
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9._+-]{1,64}");
    private static final JsonReader.Limits JSON = new JsonReader.Limits(MAX_BYTES, 4, 4 * MAX_FILES + 16, 1024);

    /**
     * One file.
     *
     * @param path the path under the skills directory
     * @param sha256 the SHA-256 of the file as it was installed
     */
    public record Entry(String path, String sha256) {
    }

    /** Copies the list. */
    public Manifest {
        files = List.copyOf(files);
    }

    /**
     * Whether a path can be in a manifest.
     *
     * @param path the path under the skills directory
     * @return whether it names a file under a {@code s7-*} skill directory
     */
    public static boolean validPath(String path) {
        return path.length() <= 200 && PATH.matcher(path).matches() && !path.contains("--");
    }

    /**
     * The skill of a path: its first directory.
     *
     * @param path a valid path
     * @return the name of the skill
     */
    public static String skillOf(String path) {
        return path.substring(0, path.indexOf('/'));
    }

    /**
     * Reads the manifest of a skills directory.
     *
     * @param dir the skills directory
     * @return the manifest, or empty when there is none
     * @throws IOException if the file cannot be read, is a symbolic link, or is not a valid manifest
     */
    public static Optional<Manifest> read(Path dir) throws IOException {
        Path file = dir.resolve(FILE);
        if (Files.isSymbolicLink(file)) {
            throw new IOException(file + " is a symbolic link");
        }
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        String text;
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new IOException(file + " is larger than " + MAX_BYTES + " bytes");
            }
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
        try {
            return Optional.of(parse(JsonReader.readObject(text, JSON)));
        } catch (JsonException | ClassCastException | IllegalArgumentException e) {
            throw new IOException(file + " is not a valid manifest: " + e.getMessage(), e);
        }
    }

    private static Manifest parse(Map<String, Object> doc) {
        if (!SCHEMA.equals(doc.get("schema"))) {
            throw new IllegalArgumentException("the schema is not " + SCHEMA);
        }
        String version = (String) doc.get("version");
        if (version == null || !VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("the version is not valid");
        }
        List<?> list = (List<?>) doc.get("files");
        if (list == null || list.size() > MAX_FILES) {
            throw new IllegalArgumentException("no list of files, or more than " + MAX_FILES);
        }
        List<Entry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object o : list) {
            Map<?, ?> m = (Map<?, ?>) o;
            String path = (String) m.get("path");
            String sha = (String) m.get("sha256");
            if (path == null || !validPath(path)) {
                throw new IllegalArgumentException("a path is not under an s7-* skill directory");
            }
            if (sha == null || !SHA.matcher(sha).matches()) {
                throw new IllegalArgumentException("the SHA-256 of " + path + " is not valid");
            }
            if (!seen.add(path)) {
                throw new IllegalArgumentException(path + " is listed twice");
            }
            entries.add(new Entry(path, sha));
        }
        return new Manifest(version, entries);
    }

    /** The text of the manifest, in JSON. */
    public String text() {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("schema", SCHEMA);
        doc.put("version", version);
        List<Object> list = new ArrayList<>();
        for (Entry e : files) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("path", e.path());
            m.put("sha256", e.sha256());
            list.add(m);
        }
        doc.put("files", list);
        return Json.write(doc, true) + "\n";
    }
}
