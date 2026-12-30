package com.monindo.protocol.s7comm.cli.config;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Changes the site profiles of {@link Dirs#sites()}. A change keeps each key that it does not name, checks the whole profile before
 * it writes, and replaces the file in one step. Two programs cannot lose a change of each other. A read-only profile does not
 * change here: a person removes its lock in the file.
 */
public final class SiteWriter {

    /** What must be there before a change. */
    public enum Mode {
        /** No profile with this name. */
        ADD,
        /** A profile, or none: the new one takes its place. */
        REPLACE,
        /** A profile, whose other keys stay. */
        CHANGE
    }

    private static final ReentrantLock ONE = new ReentrantLock();

    private SiteWriter() {
    }

    /** The file of a profile. The name is checked: it is never a path. */
    public static Path file(Dirs dirs, String name) {
        try {
            return dirs.sites().resolve(SiteProfile.name("the name of the profile", name) + ".json");
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, Text.oneLine(e.getMessage()));
        }
    }

    /**
     * Changes a profile.
     *
     * @param dirs the directories
     * @param name the name of the profile
     * @param mode what must be there before
     * @param edit changes the members of the file, in their order
     * @return the profile after the change
     * @throws IOException if the file cannot be read or written
     */
    public static SiteProfile save(Dirs dirs, String name, Mode mode, Consumer<Map<String, Object>> edit) throws IOException {
        Path file = file(dirs, name);
        return locked(dirs, () -> {
            boolean there = Files.exists(file);
            if (mode == Mode.ADD && there) {
                throw new CliException(ExitCode.USAGE, "the site profile " + name + " exists: " + file
                        + ". 's7 site set' changes it, and --replace replaces it");
            }
            Map<String, Object> members = new LinkedHashMap<>();
            members.put("schema", SiteProfile.SCHEMA);
            if (there || mode == Mode.CHANGE) {
                unlocked(dirs, name);
                if (mode == Mode.CHANGE) {
                    members = members(file);
                }
            }
            edit.accept(members);
            String text = Json.write(members, true) + "\n";
            if (text.getBytes(StandardCharsets.UTF_8).length > Limits.MAX_CONFIG_BYTES) {
                throw new CliException(ExitCode.USAGE, "nothing was saved: the profile is larger than 1 MiB");
            }
            SiteProfile profile;
            try {
                profile = SiteProfile.parse(name, text);
            } catch (JsonException | IllegalArgumentException e) {
                throw new CliException(ExitCode.USAGE, "nothing was saved: " + Text.oneLine(e.getMessage()));
            }
            // A link stays a link: its target changes.
            SecureFiles.write(there ? file.toRealPath() : file, text);
            return profile;
        });
    }

    /**
     * Deletes a profile, and the default site when it is this one.
     *
     * @throws IOException if the file cannot be deleted
     */
    public static void remove(Dirs dirs, String name) throws IOException {
        Path file = file(dirs, name);
        locked(dirs, () -> {
            unlocked(dirs, name);
            Files.delete(file);
            return null;
        });
    }

    /** Fails when the profile does not exist, is not valid or is read-only. */
    public static void unlocked(Dirs dirs, String name) {
        if (SiteProfile.load(dirs, name).readOnly()) {
            throw new CliException(ExitCode.REFUSED, "refused: the site profile " + name + " is read-only. Nothing changed. To "
                    + "change it, remove readOnly from " + file(dirs, name));
        }
    }

    private static Map<String, Object> members(Path file) throws IOException {
        try {
            return new LinkedHashMap<>(JsonReader.readObject(SecureFiles.read(file, Limits.MAX_CONFIG_BYTES)));
        } catch (JsonException e) {
            throw new CliException(ExitCode.USAGE, "the site profile " + file + ": " + Text.oneLine(e.getMessage()));
        }
    }

    /**
     * The members of an object of the file, for a change. Without the key, a new object.
     *
     * @throws CliException if the value is not an object
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Map<String, Object> members, String key) {
        Object old = members.get(key);
        if (old != null && !(old instanceof Map<?, ?>)) {
            throw new CliException(ExitCode.USAGE, "nothing was saved: " + key + " must be an object");
        }
        Map<String, Object> copy = new LinkedHashMap<>(old == null ? Map.of() : (Map<String, Object>) old);
        members.put(key, copy);
        return copy;
    }

    /** Sets a member; an empty text removes it, and {@code null} leaves it. */
    public static void put(Map<String, Object> members, String key, Object value) {
        if ("".equals(value)) {
            members.remove(key);
        } else if (value != null) {
            members.put(key, value);
        }
    }

    @FunctionalInterface
    private interface Work<T> {
        T run() throws IOException;
    }

    private static <T> T locked(Dirs dirs, Work<T> work) throws IOException {
        SecureFiles.directories(dirs.sites());
        ONE.lock(); // One process has a file lock once.
        try (FileChannel channel = FileChannel.open(dirs.sites().resolve(".lock"),
                Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE), SecureFiles.fileAttributes(dirs.sites()));
                FileLock held = channel.lock()) {
            if (!held.isValid()) {
                throw new IOException("the directory of the site profiles is in use");
            }
            return work.run();
        } finally {
            ONE.unlock();
        }
    }
}
