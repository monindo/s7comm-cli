package com.monindo.protocol.s7comm.cli.ui;

import java.io.Writer;
import java.util.function.Consumer;

/** What a job writes: each line goes to its reader at once, or the whole text stays here. The size is bounded. Thread-safe. */
final class JobOutput extends Writer {

    private final StringBuilder text = new StringBuilder();
    private final int max;
    private final Consumer<String> line;
    private boolean overflow;

    /**
     * Makes an output.
     *
     * @param max  the most characters of the text, or of one line. The rest is lost
     * @param line takes each line, or {@code null} to keep the text
     */
    JobOutput(int max, Consumer<String> line) {
        this.max = max;
        this.line = line;
    }

    @Override
    public synchronized void write(char[] chars, int off, int len) {
        for (int i = off; i < off + len; i++) {
            if (line != null && chars[i] == '\n') {
                end();
            } else if (text.length() < max) {
                text.append(chars[i]);
            } else {
                overflow = true;
            }
        }
    }

    private void end() {
        String s = text.toString().strip();
        text.setLength(0);
        if (!s.isEmpty()) {
            line.accept(s);
        }
    }

    @Override
    public void flush() {
        // Nothing waits here: a line goes out at its end.
    }

    @Override
    public synchronized void close() {
        if (line != null) {
            end();
        }
    }

    synchronized boolean overflow() {
        return overflow;
    }

    /** The text that stayed. */
    synchronized String text() {
        return text.toString();
    }
}
