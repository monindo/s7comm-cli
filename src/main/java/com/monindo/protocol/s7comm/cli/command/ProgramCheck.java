package com.monindo.protocol.s7comm.cli.command;

import picocli.CommandLine.Option;

/** Whether a write by name may go to a CPU that cannot check that its program is still the same. */
final class ProgramCheck {

    static final String OPTION = "--unchecked-program";

    @Option(names = OPTION, description = "Write by name also when the CPU cannot check that its program is still the same: a "
            + "member of a structure, an array, an element of one, or a tag. DANGER: if somebody loads another program at this "
            + "moment, the value can go to another variable.")
    private boolean unchecked;

    boolean unchecked() {
        return unchecked;
    }
}
