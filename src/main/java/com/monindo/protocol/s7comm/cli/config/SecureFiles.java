package com.monindo.protocol.s7comm.cli.config;

import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

/**
 * Files of the CLI that other users must not read: profiles, cache, audit trail, state. Directories are created with
 * mode 0700 and files with mode 0600 on a POSIX file system; on another file system, the access rights of the parent
 * directory apply. Reads are bounded.
 */
public final class SecureFiles {

    private static final Set<PosixFilePermission> DIR = PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE = PosixFilePermissions.fromString("rw-------");

    private SecureFiles() {
    }

    /** Whether the file system of a path has POSIX permissions. */
    public static boolean posix(Path path) {
        return path.getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    /**
     * Creates a directory and its missing parents, each new one with mode 0700.
     *
     * @param dir the directory
     * @throws IOException if a directory cannot be created, or a file is in the way
     */
    public static void directories(Path dir) throws IOException {
        Path abs = dir.toAbsolutePath();
        Path parent = abs.getParent();
        if (Files.isDirectory(abs)) {
            return;
        }
        if (parent != null) {
            directories(parent);
        }
        try {
            if (posix(abs)) {
                Files.createDirectory(abs, PosixFilePermissions.asFileAttribute(DIR));
            } else {
                Files.createDirectory(abs);
            }
        } catch (FileAlreadyExistsException e) {
            if (!Files.isDirectory(abs)) {
                throw e;
            }
        }
    }

    /** The attribute of a new file with mode 0600, when the file system has POSIX permissions. */
    public static FileAttribute<?>[] fileAttributes(Path path) {
        return posix(path) ? new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(FILE)}
                : new FileAttribute<?>[0];
    }

    /**
     * Writes a file in one step: a new file with mode 0600 next to it, forced to the disk, then a move over it. A
     * reader sees the old content or the new one, never a part.
     *
     * @param file the file
     * @param content the text, written in UTF-8
     * @throws IOException if the file cannot be written
     */
    public static void write(Path file, String content) throws IOException {
        Path abs = file.toAbsolutePath();
        Path dir = abs.getParent();
        if (dir == null) {
            throw new IOException(file + " is not a file in a directory");
        }
        directories(dir);
        Path tmp = Files.createTempFile(dir, ".s7-", ".tmp", fileAttributes(dir));
        try {
            try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(content.getBytes(StandardCharsets.UTF_8));
                while (buffer.hasRemaining()) {
                    out.write(buffer);
                }
                out.force(true);
            }
            try {
                Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Why a file operation failed, in words: the message of a {@link java.nio.file.NoSuchFileException} is only the
     * path, which says nothing.
     *
     * @param e the failure
     * @return the reason, on one line
     */
    public static String reason(IOException e) {
        return switch (e) {
            case java.nio.file.NoSuchFileException n -> "the file does not exist";
            case java.nio.file.AccessDeniedException a -> "permission denied";
            case java.nio.file.NotDirectoryException n -> "a part of the path is not a directory";
            case java.nio.file.FileAlreadyExistsException f -> "the file exists";
            case java.nio.file.DirectoryNotEmptyException d -> "the directory is not empty";
            default -> e.getMessage() == null ? e.getClass().getSimpleName() : Text.oneLine(e.getMessage());
        };
    }

    /**
     * Reads a text file, up to a size.
     *
     * @param file the file
     * @param maxBytes the largest size, in bytes
     * @return the text, decoded as UTF-8
     * @throws IOException if the file cannot be read, or is larger than {@code maxBytes}
     */
    public static String read(Path file, long maxBytes) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] bytes = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, maxBytes + 1));
            if (bytes.length > maxBytes) {
                throw new IOException("the file is larger than " + maxBytes + " bytes");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }
}
