package com.monindo.protocol.s7comm.cli;

/** A failure that a command reports with a message and an exit code, without a stack trace. */
public final class CliException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ExitCode exitCode;

    /** Makes the failure, with a message of one line. */
    public CliException(ExitCode exitCode, String message) {
        super(message);
        this.exitCode = exitCode;
    }

    /** The exit code of the run. */
    public ExitCode exitCode() {
        return exitCode;
    }
}
