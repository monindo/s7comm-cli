package com.monindo.protocol.s7comm.cli;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The request to stop one command, when the process goes on: a page stops one of its operations with it. A command that must finish
 * its work first listens with a {@link Stop}. Thread-safe.
 */
public final class StopSignal {

    private final List<Stop> stops = new ArrayList<>();
    private boolean requested;

    synchronized void add(Stop stop) {
        stops.add(stop);
        if (requested) {
            stop.ask();
        }
    }

    synchronized void remove(Stop stop) {
        stops.remove(stop);
    }

    /**
     * Asks the command to stop.
     *
     * @return whether the command listens, and ends by itself. Without it, an interruption is the only way
     */
    public synchronized boolean request() {
        requested = true;
        stops.forEach(Stop::ask);
        return !stops.isEmpty();
    }

    /** The longest time that the command needs to finish its work; zero when it does not listen. */
    public synchronized Duration limit() {
        return stops.stream().map(Stop::limit).max(Duration::compareTo).orElse(Duration.ZERO);
    }
}
