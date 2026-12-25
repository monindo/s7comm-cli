package com.monindo.protocol.s7comm.cli.skills;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Installs, updates and removes skills in one skills directory, with its manifest.
 *
 * <p>The rules: a file is replaced or deleted only when it is the file that the CLI installed (its SHA-256 is in the
 * manifest), or with {@code force}. A file that the user changed, or that the CLI did not install, is kept and
 * reported. The CLI never writes or deletes through a symbolic link inside a skill directory. With {@code dryRun},
 * the result says what would happen, and nothing changes.
 */
public final class Installer {

    private static final long MAX_FILE = 1 << 20;

    /** What happened to one file. */
    public enum Result {
        /** The file was absent: written. */
        WRITTEN,
        /** The file was the one the CLI installed, or {@code force} was given: replaced. */
        REPLACED,
        /** The file is already the same. */
        UNCHANGED,
        /** The user changed the file after the install: kept. */
        KEPT_CHANGED,
        /** The CLI did not install the file: kept. */
        KEPT_NOT_OURS,
        /** Deleted. */
        REMOVED,
        /** The file of the manifest is not there. */
        ABSENT;

        /** The name in the output: lower case with hyphens. */
        public String word() {
            return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        }

        /** Whether the file was kept against the request. */
        public boolean kept() {
            return this == KEPT_CHANGED || this == KEPT_NOT_OURS;
        }
    }

    /**
     * One file and what happened to it.
     *
     * @param path the path under the skills directory
     * @param result what happened
     */
    public record Step(String path, Result result) {
    }

    /**
     * The result for one skills directory.
     *
     * @param target the directory
     * @param steps one step for each file, in order
     */
    public record Outcome(Target target, List<Step> steps) {

        /** Copies the list. */
        public Outcome {
            steps = List.copyOf(steps);
        }

        /** Whether some files were kept against the request. */
        public boolean kept() {
            return steps.stream().anyMatch(s -> s.result().kept());
        }
    }

    private Installer() {
    }

    /**
     * Installs or updates skills.
     *
     * @param target the skills directory
     * @param shipped the skills of the CLI
     * @param names the skills to install; empty for every skill (install) or every skill of the manifest (update)
     * @param version the version of the CLI, for the manifest
     * @param update whether this is an update: the directory must have a manifest
     * @param force replace the files that the user changed or that the CLI did not install
     * @param dryRun change nothing
     * @return what happened to each file
     * @throws IOException if a file cannot be read or written, if the manifest is not valid, if a symbolic link is in
     *         the way, or if an update finds no manifest
     */
    public static Outcome install(Target target, List<Skill> shipped, Collection<String> names, String version,
            boolean update, boolean force, boolean dryRun) throws IOException {
        Path dir = target.directory();
        Optional<Manifest> old = Manifest.read(dir);
        if (update && old.isEmpty()) {
            throw new NoManifestException(dir);
        }
        List<Manifest.Entry> oldFiles = old.map(Manifest::files).orElse(List.of());
        Map<String, String> oldSums = new HashMap<>();
        oldFiles.forEach(e -> oldSums.put(e.path(), e.sha256()));
        Set<String> selected = new LinkedHashSet<>(names);
        if (selected.isEmpty()) {
            if (update) {
                oldFiles.forEach(e -> selected.add(Manifest.skillOf(e.path())));
            } else {
                shipped.forEach(s -> selected.add(s.name()));
            }
        }
        List<Step> steps = new ArrayList<>();
        List<Manifest.Entry> next = new ArrayList<>();
        for (Manifest.Entry e : oldFiles) {
            if (!selected.contains(Manifest.skillOf(e.path()))) {
                next.add(e);
            }
        }
        Set<String> shippedPaths = new HashSet<>();
        for (Skill s : shipped) {
            if (!selected.contains(s.name())) {
                continue;
            }
            for (SkillFile f : s.files()) {
                shippedPaths.add(f.path());
                Path p = resolve(dir, f.path());
                String sum = f.sha256();
                Optional<String> current = sha(p);
                Result r;
                if (current.isEmpty()) {
                    r = Result.WRITTEN;
                } else if (current.get().equals(sum)) {
                    r = Result.UNCHANGED;
                } else if (current.get().equals(oldSums.get(f.path())) || force) {
                    r = Result.REPLACED;
                } else {
                    r = oldSums.containsKey(f.path()) ? Result.KEPT_CHANGED : Result.KEPT_NOT_OURS;
                }
                if ((r == Result.WRITTEN || r == Result.REPLACED) && !dryRun) {
                    write(p, f.content());
                }
                if (r == Result.KEPT_CHANGED) {
                    next.add(new Manifest.Entry(f.path(), oldSums.get(f.path())));
                } else if (r != Result.KEPT_NOT_OURS) {
                    next.add(new Manifest.Entry(f.path(), sum));
                }
                steps.add(new Step(f.path(), r));
            }
        }
        for (Manifest.Entry e : oldFiles) {
            if (selected.contains(Manifest.skillOf(e.path())) && !shippedPaths.contains(e.path())) {
                Result r = delete(dir, e, force, dryRun);
                if (r == Result.KEPT_CHANGED) {
                    next.add(e);
                }
                if (r != Result.ABSENT) {
                    steps.add(new Step(e.path(), r));
                }
            }
        }
        if (!dryRun) {
            removeEmptyDirectories(dir, oldFiles);
            write(dir.resolve(Manifest.FILE), new Manifest(version, next).text().getBytes(StandardCharsets.UTF_8));
        }
        return new Outcome(target, steps);
    }

    /**
     * Removes skills that the CLI installed.
     *
     * @param target the skills directory
     * @param names the skills to remove; empty for every skill of the manifest
     * @param force delete the files that the user changed
     * @param dryRun change nothing
     * @return what happened to each file of the manifest
     * @throws IOException if a file cannot be deleted, if the manifest is not valid or absent, or if a symbolic link
     *         is in the way
     */
    public static Outcome remove(Target target, Collection<String> names, boolean force, boolean dryRun)
            throws IOException {
        Path dir = target.directory();
        Manifest old = Manifest.read(dir).orElseThrow(() -> new NoManifestException(dir));
        Set<String> selected = new HashSet<>(names);
        List<Step> steps = new ArrayList<>();
        List<Manifest.Entry> next = new ArrayList<>();
        for (Manifest.Entry e : old.files()) {
            if (!selected.isEmpty() && !selected.contains(Manifest.skillOf(e.path()))) {
                next.add(e);
                continue;
            }
            Result r = delete(dir, e, force, dryRun);
            if (r == Result.KEPT_CHANGED) {
                next.add(e);
            }
            steps.add(new Step(e.path(), r));
        }
        if (!dryRun) {
            removeEmptyDirectories(dir, old.files());
            Path manifest = dir.resolve(Manifest.FILE);
            if (next.isEmpty()) {
                Files.deleteIfExists(manifest);
            } else {
                write(manifest, new Manifest(old.version(), next).text().getBytes(StandardCharsets.UTF_8));
            }
        }
        return new Outcome(target, steps);
    }

    /** The directory has no manifest: nothing of the CLI is installed there. */
    public static final class NoManifestException extends IOException {

        private static final long serialVersionUID = 1L;

        NoManifestException(Path dir) {
            super("no skills of s7 are installed in " + dir);
        }
    }

    private static Result delete(Path dir, Manifest.Entry e, boolean force, boolean dryRun) throws IOException {
        Path p = resolve(dir, e.path());
        Optional<String> current = sha(p);
        if (current.isEmpty()) {
            return Result.ABSENT;
        }
        if (!current.get().equals(e.sha256()) && !force) {
            return Result.KEPT_CHANGED;
        }
        if (!dryRun) {
            Files.deleteIfExists(p);
        }
        return Result.REMOVED;
    }

    /** The directories of the skills and their subdirectories, deepest first, deleted when they are empty. */
    private static void removeEmptyDirectories(Path dir, List<Manifest.Entry> files) throws IOException {
        Set<String> dirs = new TreeSet<>((a, b) -> b.length() != a.length() ? b.length() - a.length()
                : a.compareTo(b));
        for (Manifest.Entry e : files) {
            String path = e.path();
            for (int i = path.lastIndexOf('/'); i > 0; i = path.lastIndexOf('/', i - 1)) {
                dirs.add(path.substring(0, i));
            }
        }
        for (String d : dirs) {
            Path p = dir.resolve(d);
            if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                try (var s = Files.list(p)) {
                    if (s.findAny().isPresent()) {
                        continue;
                    }
                }
                try {
                    Files.delete(p);
                } catch (DirectoryNotEmptyException | NoSuchFileException e) {
                    // Another process wrote or deleted it: keep it.
                }
            }
        }
    }

    /**
     * The file of a path, after the checks: a valid path, and no symbolic link from the skill directory down.
     */
    static Path resolve(Path dir, String path) throws IOException {
        if (!Manifest.validPath(path)) {
            throw new IOException(path + " is not a path of an s7 skill");
        }
        if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(dir)) {
            throw new IOException(dir + " is not a directory");
        }
        Path p = dir;
        for (String part : path.split("/")) {
            p = p.resolve(part);
            if (Files.isSymbolicLink(p)) {
                throw new IOException(p + " is a symbolic link: s7 does not write or delete through it");
            }
        }
        return p;
    }

    /** The SHA-256 of a file, or empty when it is absent; a file that is too large gets no match. */
    private static Optional<String> sha(Path p) throws IOException {
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException(p + " is not a file");
        }
        try (InputStream in = Files.newInputStream(p)) {
            byte[] bytes = in.readNBytes((int) MAX_FILE + 1);
            return Optional.of(bytes.length > MAX_FILE ? "large" : SkillFile.sha256(bytes));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    /**
     * Writes a file through a temporary file in its directory, forced to the disk, then moved in place. The file gets
     * the permissions of the user's umask, as the other files of the project or the home directory.
     */
    private static void write(Path file, byte[] content) throws IOException {
        Path parent = file.getParent();
        if (parent == null) {
            throw new IOException(file + " has no directory");
        }
        Files.createDirectories(parent);
        Path tmp = parent.resolve(".s7-" + UUID.randomUUID() + ".tmp");
        try {
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ch.write(java.nio.ByteBuffer.wrap(content));
                ch.force(true);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
