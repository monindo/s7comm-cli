package com.monindo.protocol.s7comm.cli;

import com.monindo.protocol.s7comm.ConnectionClosedException;
import com.monindo.protocol.s7comm.OverloadException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7SymbolException;
import com.monindo.protocol.s7comm.S7TimeoutException;

/** The exit codes of the command. They are stable: a script can test them. */
public enum ExitCode {
    /** The command did what it was asked. */
    SUCCESS(0, "success"),
    /** A fault of the command or of the host. */
    INTERNAL(1, "internal error"),
    /** The command line is wrong. */
    USAGE(2, "usage error"),
    /** The CPU did not answer. */
    NO_ANSWER(3, "no answer: wrong address, no network, timeout"),
    /** The CPU answered with a failure. */
    DEVICE_ERROR(4, "the CPU refused, or its answer does not decode"),
    /** A safety rule stopped the command before it sent a change. */
    REFUSED(5, "refused by a safety rule: read-only or not confirmed"),
    /** Some values failed; the output has the others. */
    PARTIAL(6, "partial result");

    private final int code;
    private final String meaning;

    ExitCode(int code, String meaning) {
        this.code = code;
        this.meaning = meaning;
    }

    /** The number that the process returns. */
    public int code() {
        return code;
    }

    /** What the code means, in one line. */
    public String meaning() {
        return meaning;
    }

    /** The exit code of a failure. */
    public static ExitCode of(Throwable failure) {
        return switch (failure) {
            case CliException e -> e.exitCode();
            case S7TimeoutException e -> NO_ANSWER;
            case ConnectionClosedException e -> NO_ANSWER;
            case OverloadException e -> INTERNAL;
            case S7SymbolException e -> symbol(e);
            case S7Exception e -> DEVICE_ERROR;
            case IllegalArgumentException e -> USAGE;
            default -> INTERNAL;
        };
    }

    private static ExitCode symbol(S7SymbolException e) {
        return switch (e.reason()) {
            case BAD_NAME, NOT_FOUND, NOT_A_VARIABLE, TYPE_NOT_SUPPORTED -> USAGE;
            case PROGRAM_NOT_CHECKED -> REFUSED;
            case TYPE_CHANGED, PROGRAM_CHANGED -> DEVICE_ERROR;
        };
    }
}
