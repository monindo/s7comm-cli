package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.Console;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import picocli.CommandLine.Mixin;

/** A command that can change a CPU. Each change goes through the {@link SafetyGate}. */
abstract class ChangeCommand extends CpuTarget {

    @Mixin
    private SafetyGate gate;

    ChangeCommand(Console console) {
        super(console);
    }

    /** Asks before a change, and sends it. Returns false for a dry run: nothing was sent. */
    final boolean change(String command, SafetyGate.Change change, Supplier<CompletionStage<Void>> request) {
        if (!gate.confirm(console(), target(), List.of(change))) {
            return false;
        }
        gate.send(console(), command, target(), change, request);
        return true;
    }
}
