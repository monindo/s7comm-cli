package com.monindo.protocol.s7comm.cli;

import java.util.List;

/**
 * A question before something changes, as data: a terminal shows the text, and a page shows each item.
 *
 * @param kind  what the question is about
 * @param text  the whole question on one line
 * @param items what the person confirms: all of it
 * @param name  the name of the CPU that the person types before a strong change, or {@code null}
 */
public record Question(Kind kind, String text, List<Item> items, String name) {

    /** What a question is about. */
    public enum Kind {
        /** Changes of values, or of the state of a CPU. */
        CHANGE,
        /** One dangerous action of a command, asked alone. */
        ACTION,
        /** The certificate of a CPU, to compare. */
        CERTIFICATE,
        /** Files on this computer. */
        FILES
    }

    /**
     * One thing that the person confirms.
     *
     * @param cpu    the CPU, or {@code null}
     * @param text   what it does, on one line
     * @param target the address, the variable or the file, or {@code null}
     * @param before the value before as JSON, or {@code null}
     * @param value  the new value as JSON, or {@code null}
     */
    public record Item(String cpu, String text, String target, Object before, Object value) {
    }

    /** Copies the list. */
    public Question {
        items = List.copyOf(items);
    }
}
