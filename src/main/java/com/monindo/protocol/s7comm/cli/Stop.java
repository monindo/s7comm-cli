package com.monindo.protocol.s7comm.cli;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Ctrl+C for a command that must finish its work first, for example to put a value back. At the signal, the process asks the
 * command to stop, then waits until the command closes this object, for a limited time. Before {@link #hold()}, there is
 * nothing to finish and the process ends at once. The command does the work on its own thread: one thread only uses the
 * client, the audit trail and the report.
 */
public final class Stop implements AutoCloseable {

    private final CountDownLatch requested = new CountDownLatch(1);
    private final CountDownLatch finished = new CountDownLatch(1);
    private final Consumer<String> note;
    private final Duration limit;
    private final String text;
    private final Thread hook;
    private final StopSignal signal;
    private volatile boolean held;

    /**
     * Starts to watch for the end of the process.
     *
     * @param note  takes a line for the user
     * @param limit how long the process waits for the command
     * @param text  what the user reads after Ctrl+C
     */
    public Stop(Consumer<String> note, Duration limit, String text) {
        this(note, limit, text, null);
    }

    /**
     * Starts to watch for the end of the process, or for the signal of the console when it has one.
     *
     * @param console where the command runs
     * @param limit   how long the command can need after the request
     * @param text    what the user reads after the request
     */
    public Stop(Console console, Duration limit, String text) {
        this(console.note(), limit, text, console.stop().orElse(null));
    }

    private Stop(Consumer<String> note, Duration limit, String text, StopSignal signal) {
        this.signal = signal;
        this.note = Objects.requireNonNull(note, "note");
        this.limit = Objects.requireNonNull(limit, "limit");
        this.text = Objects.requireNonNull(text, "text");
        this.hook = new Thread(this::request, "s7-stop");
        if (signal == null) {
            Runtime.getRuntime().addShutdownHook(hook);
        } else {
            signal.add(this);
        }
    }

    /** Asks the command to stop, and does not wait: the process goes on. */
    void ask() {
        if (!requested()) {
            requested.countDown();
            note.accept(text);
        }
    }

    Duration limit() {
        return limit;
    }

    /** Asks the command to stop and waits for it. The shutdown hook calls it. */
    void request() {
        requested.countDown();
        // A command that calls hold() after this line sees the request, and starts no work.
        if (!held) {
            return;
        }
        note.accept(text);
        try {
            if (!finished.await(limit.toMillis(), TimeUnit.MILLISECONDS)) {
                note.accept("s7: stopped before the command finished: read the report and the audit trail");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** From now on, the process waits for the command. Read {@link #requested()} after it, before the work starts. */
    public void hold() {
        held = true;
    }

    /** Whether the user asked to stop. */
    public boolean requested() {
        return requested.getCount() == 0;
    }

    /**
     * Waits, but not longer than until the user asks to stop.
     *
     * @param time the longest time
     * @return whether the user asked to stop
     */
    public boolean pause(Duration time) {
        try {
            return requested.await(time.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    /** The command has finished: the process can end. */
    @Override
    public void close() {
        finished.countDown();
        if (signal != null) {
            signal.remove(this);
            return;
        }
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException e) {
            // The process ends already, and the hook runs.
        }
    }
}
