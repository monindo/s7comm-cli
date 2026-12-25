package com.monindo.protocol.s7comm.cli.skills;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * One file of a skill. Immutable: the content is copied in and out.
 *
 * @param path the path under the skills directory, with {@code /}: {@code s7-cli/references/objects.md}
 * @param content the bytes of the file
 */
public record SkillFile(String path, byte[] content) {

    /** Checks and copies the values. */
    public SkillFile {
        Objects.requireNonNull(path, "path");
        content = content.clone();
    }

    /** The bytes of the file, a copy. */
    @Override
    public byte[] content() {
        return content.clone();
    }

    /** The text of the file, in UTF-8. */
    public String text() {
        return new String(content, StandardCharsets.UTF_8);
    }

    /** The SHA-256 of the file, in lower-case hexadecimal. */
    public String sha256() {
        return sha256(content);
    }

    /**
     * The SHA-256 of some bytes.
     *
     * @param bytes the bytes
     * @return 64 lower-case hexadecimal digits
     */
    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SkillFile f && f.path.equals(path) && java.util.Arrays.equals(f.content, content);
    }

    @Override
    public int hashCode() {
        return path.hashCode() * 31 + java.util.Arrays.hashCode(content);
    }

    @Override
    public String toString() {
        return path + " (" + content.length + " bytes)";
    }
}
