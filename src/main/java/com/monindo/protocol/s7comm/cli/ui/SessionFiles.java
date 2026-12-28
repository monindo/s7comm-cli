package com.monindo.protocol.s7comm.cli.ui;

import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The files of one run of the page: what the person uploads, and what the commands write for a download. The page knows a random
 * identifier and a name, never a path. The directory is private, and the end of the run deletes it. Thread-safe.
 */
final class SessionFiles implements AutoCloseable {

    private static final int BUFFER = 64 << 10;

    /**
     * One file.
     *
     * @param id   its identifier
     * @param name the name that the person sees
     * @param path where it is
     * @param size its size in octets
     */
    record Item(String id, String name, Path path, long size) {

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("file", id);
            m.put("name", name);
            m.put("size", size);
            return m;
        }
    }

    /** An upload over a limit. */
    static final class TooLargeException extends IOException {
        private static final long serialVersionUID = 1L;

        TooLargeException() {
            super("the file is over " + (Limits.UI_UPLOAD >> 20) + " MiB");
        }
    }

    private final Path root;
    private final Path kept;
    private final Supplier<String> random;
    private final Map<String, Item> items = new LinkedHashMap<>();

    /**
     * Makes the store. A directory comes with the first file.
     *
     * @param state  the state directory of the command
     * @param random gives random identifiers
     */
    SessionFiles(Path state, Supplier<String> random) {
        this.random = random;
        this.root = state.toAbsolutePath().resolve("ui").resolve(random.get());
        this.kept = state.toAbsolutePath().resolve("reports");
    }

    /** A file name without a path and without a surprise: other characters become a line. */
    static String clean(String name) {
        String last = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        String s = last.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("^\\.+", "");
        return s.isEmpty() ? "file" : s.substring(0, Math.min(s.length(), 100));
    }

    /** Takes an upload. */
    Item upload(String name, InputStream in) throws IOException {
        String id = random.get();
        Path file = directory(id).resolve(clean(name));
        long size = 0;
        boolean ok = false;
        try (OutputStream out = Files.newOutputStream(Files.createFile(file, SecureFiles.fileAttributes(file)),
                StandardOpenOption.WRITE)) {
            byte[] b = new byte[BUFFER];
            for (int n = in.read(b); n >= 0; n = in.read(b)) {
                size += n;
                if (size > Limits.UI_UPLOAD) {
                    throw new TooLargeException();
                }
                out.write(b, 0, n);
            }
            ok = true;
        } finally {
            if (!ok) {
                Files.deleteIfExists(file);
            }
        }
        return add(new Item(id, clean(name), file, size));
    }

    /** A new private directory for the files of one operation. */
    Path directory(String id) throws IOException {
        Path dir = root.resolve(id);
        SecureFiles.directories(dir);
        return dir;
    }

    /** The directory of the reports that stay after the end of the page. */
    Path kept() throws IOException {
        SecureFiles.directories(kept);
        return kept;
    }

    /** Makes the files that a command wrote available. */
    List<Item> take(Path place) throws IOException {
        List<Item> found = new ArrayList<>();
        if (Files.isDirectory(place)) {
            try (Stream<Path> all = Files.list(place)) {
                for (Path p : all.filter(Files::isRegularFile).sorted().toList()) {
                    found.add(add(new Item(random.get(), clean(String.valueOf(p.getFileName())), p, Files.size(p))));
                }
            }
        } else if (Files.isRegularFile(place)) {
            found.add(add(new Item(random.get(), clean(String.valueOf(place.getFileName())), place, Files.size(place))));
        }
        return found;
    }

    private Item add(Item item) throws IOException {
        List<Item> old = new ArrayList<>();
        synchronized (items) {
            items.put(item.id(), item);
            long size = items.values().stream().mapToLong(Item::size).sum();
            while (items.size() > Limits.UI_FILES || size > Limits.UI_FILES_SIZE && items.size() > 1) {
                Item first = items.remove(items.keySet().iterator().next());
                size -= first.size();
                old.add(first);
            }
        }
        for (Item i : old) {
            if (i.path().startsWith(root)) {
                Files.deleteIfExists(i.path());
            }
        }
        return item;
    }

    Optional<Item> find(Object id) {
        synchronized (items) {
            return id instanceof String s ? Optional.ofNullable(items.get(s)) : Optional.empty();
        }
    }

    /** A text without the private directories of this store. */
    String hide(String text) {
        return text.replace(root + java.io.File.separator, "").replace(kept + java.io.File.separator, "reports/");
    }

    /** Deletes the files of this run. The kept reports stay. */
    @Override
    public void close() throws IOException {
        if (Files.isDirectory(root)) {
            List<Path> all;
            try (Stream<Path> walk = Files.walk(root)) {
                all = walk.sorted(java.util.Comparator.reverseOrder()).toList();
            }
            for (Path p : all) {
                Files.deleteIfExists(p);
            }
        }
    }
}
