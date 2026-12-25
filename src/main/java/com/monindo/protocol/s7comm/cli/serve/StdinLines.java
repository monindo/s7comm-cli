package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.cli.config.Limits;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Standard input of one run of {@code serve}, as lines. One thread reads it for the whole run, because a read that
 * waits cannot be stopped: a reload changes the {@link Serve} that gets the lines, not the reader. A line that arrives
 * between two configurations waits for the next one. Nothing is read before the first one asks. Thread-safe.
 */
public final class StdinLines {

    private final InputStream in;
    private Serve receiver;
    private boolean started;

    /**
     * Lines that nobody reads yet.
     *
     * @param in standard input
     */
    public StdinLines(InputStream in) {
        this.in = Objects.requireNonNull(in, "in");
    }

    /** Gives the next lines to a device. The first call starts the reader. */
    synchronized void attach(Serve serve) {
        receiver = serve;
        notifyAll();
        if (!started) {
            started = true;
            Thread.ofPlatform().name("s7-serve-stdin").daemon(true).start(this::read);
        }
    }

    /** Gives no more lines to a device. After this, no line of the device is still being handled. */
    synchronized void detach(Serve serve) {
        if (receiver == serve) {
            receiver = null;
        }
    }

    private void read() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder line = new StringBuilder();
            int c;
            while ((c = r.read()) >= 0) {
                if (c != '\n') {
                    // One character over the limit is kept, so that the device refuses the line.
                    if (line.length() <= Limits.MAX_SOURCE_BYTES) {
                        line.append((char) c);
                    }
                    continue;
                }
                deliver(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) {
                deliver(line.toString());
            }
        } catch (IOException e) {
            failed(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private synchronized void deliver(String line) throws InterruptedException {
        while (receiver == null) {
            wait();
        }
        receiver.accept(line);
    }

    private synchronized void failed(IOException e) {
        if (receiver != null) {
            receiver.inputFailed(e);
        }
    }
}
