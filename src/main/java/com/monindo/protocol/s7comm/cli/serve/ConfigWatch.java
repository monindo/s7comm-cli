package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.cli.config.Limits;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Watches the configuration file for {@code --watch-config}. It reads the file at each {@link #INTERVAL} and keeps a
 * digest of its content: a new content that stays the same for one more interval calls the action once, so that an
 * editor that writes the file in several steps gives one reload. Reading the content works the same on every system,
 * and also sees a file that a link replaces. One daemon thread. Close it to stop.
 */
public final class ConfigWatch implements AutoCloseable {

    /** The time between two reads of the file. */
    static final Duration INTERVAL = Duration.ofSeconds(1);
    private static final byte[] MISSING = new byte[0];

    private final Path file;
    private final Runnable action;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "s7-serve-watch");
        t.setDaemon(true);
        return t;
    });
    private byte[] applied;
    private byte[] seen;

    private ConfigWatch(Path file, Runnable action) {
        this.file = file;
        this.action = action;
        this.applied = digest(file);
        this.seen = applied;
    }

    /**
     * Starts to watch a file. Its content now is the content in use.
     *
     * @param file the file
     * @param action runs after each change
     * @return the watch
     */
    public static ConfigWatch start(Path file, Runnable action) {
        ConfigWatch w = new ConfigWatch(Objects.requireNonNull(file, "file"), Objects.requireNonNull(action,
                "action"));
        long ms = INTERVAL.toMillis();
        w.timer.scheduleWithFixedDelay(w::poll, ms, ms, TimeUnit.MILLISECONDS);
        return w;
    }

    private void poll() {
        byte[] now = digest(file);
        boolean stable = Arrays.equals(now, seen);
        seen = now;
        if (stable && !Arrays.equals(now, applied)) {
            applied = now;
            action.run();
        }
    }

    /** The SHA-256 of the content, or an empty array when the file cannot be read. */
    private static byte[] digest(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) >= 0 && total <= Limits.MAX_CONFIG_BYTES) {
                md.update(buffer, 0, n);
                total += n;
            }
            return md.digest();
        } catch (IOException | SecurityException e) {
            return MISSING;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime has SHA-256", e);
        }
    }

    /** Stops the watch. Idempotent. */
    @Override
    public void close() {
        timer.shutdownNow();
    }
}
