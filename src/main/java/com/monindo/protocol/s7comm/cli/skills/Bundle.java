package com.monindo.protocol.s7comm.cli.skills;

import com.monindo.protocol.s7comm.cli.RootCommand;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The agent skills that the CLI ships, read from the resources of this package in the jar. The
 * resource {@code index.txt} lists the files, one path on each line. Each skill also gets the resource
 * {@code LICENSE} as its {@code LICENSE} file. The files of a skill are in a directory with its name, which is not a
 * valid package name: the resources add no package to the module. In {@code SKILL.md}, {@value #VERSION_TOKEN}
 * becomes the version of the CLI.
 */
public final class Bundle {

    /** The text in {@code SKILL.md} that becomes the version of the CLI. */
    public static final String VERSION_TOKEN = "@s7-cli-version@";

    private static final int MAX_FILE = 256 * 1024;

    private Bundle() {
    }

    /**
     * The skills, in the order of the index.
     *
     * @return the skills
     * @throws IllegalStateException if a resource is missing or too large: a fault of the build
     */
    public static List<Skill> skills() {
        String version = RootCommand.version();
        byte[] licence = resource("LICENSE");
        Map<String, List<SkillFile>> files = new LinkedHashMap<>();
        for (String line : new String(resource("index.txt"), StandardCharsets.UTF_8).split("\n")) {
            String path = line.strip();
            if (path.isEmpty() || path.startsWith("#")) {
                continue;
            }
            String name = path.substring(0, path.indexOf('/'));
            byte[] content = resource(path);
            if (path.endsWith("/SKILL.md")) {
                content = new String(content, StandardCharsets.UTF_8).replace(VERSION_TOKEN, version)
                        .getBytes(StandardCharsets.UTF_8);
            }
            files.computeIfAbsent(name, n -> new ArrayList<>()).add(new SkillFile(path, content));
        }
        List<Skill> skills = new ArrayList<>();
        files.forEach((name, list) -> {
            list.add(new SkillFile(name + "/LICENSE", licence));
            String skillMd = list.stream().filter(f -> f.path().equals(name + "/SKILL.md")).findFirst()
                    .orElseThrow(() -> new IllegalStateException("the skill " + name + " has no SKILL.md"))
                    .text();
            skills.add(new Skill(name, frontMatter(skillMd, "description").orElse(""), list));
        });
        return skills;
    }

    /**
     * The skill of a name.
     *
     * @param name the name
     * @return the skill, or empty
     */
    public static Optional<Skill> skill(String name) {
        return skills().stream().filter(s -> s.name().equals(name)).findFirst();
    }

    /**
     * A one-line value of the front matter of {@code SKILL.md}, without its quotes.
     *
     * @param text the text of {@code SKILL.md}
     * @param key the key, such as {@code description}
     * @return the value, or empty
     */
    static Optional<String> frontMatter(String text, String key) {
        String t = text.replace("\r\n", "\n");
        if (!t.startsWith("---\n")) {
            return Optional.empty();
        }
        int end = t.indexOf("\n---\n", 3);
        if (end < 0) {
            return Optional.empty();
        }
        for (String line : t.substring(4, end).split("\n")) {
            if (line.startsWith(key + ": ")) {
                String v = line.substring(key.length() + 2).strip();
                if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
                    v = v.substring(1, v.length() - 1).replace("\\\"", "\"");
                }
                return Optional.of(v);
            }
        }
        return Optional.empty();
    }

    private static byte[] resource(String path) {
        try (InputStream in = Bundle.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("the skill resource " + path + " is missing from the CLI");
            }
            byte[] bytes = in.readNBytes(MAX_FILE + 1);
            if (bytes.length > MAX_FILE) {
                throw new IllegalStateException("the skill resource " + path + " is too large");
            }
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the skill resource " + path, e);
        }
    }
}
