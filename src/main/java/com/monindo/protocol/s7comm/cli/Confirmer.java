package com.monindo.protocol.s7comm.cli;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/** Asks a person to confirm a change. */
@FunctionalInterface
public interface Confirmer {

    /** Asks one question. The answer is empty when nobody can answer. */
    Optional<Boolean> ask(String question);

    /** Asks one question that is there as data. By default, the person gets its text. */
    default Optional<Boolean> ask(Question question) {
        return ask(question.text());
    }

    /**
     * Confirms one question that a person approved before, and no other one. The question holds the change and the value
     * before it: another question means another change.
     *
     * @param approved the question that the person approved
     * @param other    set to {@code true} when the command asks something else
     */
    static Confirmer only(String approved, AtomicBoolean other) {
        return question -> {
            boolean same = question.equals(approved);
            other.set(!same);
            return Optional.of(same);
        };
    }

    /** As {@link #only(String, AtomicBoolean)}, for a question as data: each item must be the same. */
    static Confirmer only(Question approved, AtomicBoolean other) {
        return new Confirmer() {
            @Override
            public Optional<Boolean> ask(String question) {
                other.set(true);
                return Optional.of(false);
            }

            @Override
            public Optional<Boolean> ask(Question question) {
                boolean same = question.equals(approved);
                other.set(!same);
                return Optional.of(same);
            }
        };
    }
}
