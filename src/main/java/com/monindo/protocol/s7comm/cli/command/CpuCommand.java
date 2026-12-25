package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.S7Client;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code s7 cpu}. */
@Command(name = "cpu", description = "Stop or start a CPU. DANGER: a stop ends the control of the process at once. Make sure "
        + "that nobody is in danger, and that you may do it.")
public final class CpuCommand extends ChangeCommand {

    /** What to do. */
    enum Action { STOP, WARM, COLD }

    @Parameters(index = "1", paramLabel = "ACTION", description = "stop, warm (warm restart) or cold (cold restart: the "
            + "data goes back to its start values).")
    private Action action;

    /** Makes the command. */
    public CpuCommand(Console console) {
        super(console);
    }

    @Override
    int run(S7Client client) {
        await(client.connect()); // A wrong address stops the command before the question.
        String change = switch (action) {
            case STOP -> "STOP the CPU";
            case WARM -> "START the CPU (warm restart)";
            case COLD -> "START the CPU (cold restart, data back to the start values)";
        };
        boolean sent = change("cpu", new SafetyGate.Change(change, null, null, null, null), () -> switch (action) {
            case STOP -> client.stop();
            case WARM -> client.warmRestart();
            case COLD -> client.coldRestart();
        });
        if (!sent) {
            return ExitCode.SUCCESS.code();
        }
        Map<String, Object> d = document("cpu");
        d.put("host", host());
        d.put("done", action.name().toLowerCase(java.util.Locale.ROOT));
        emit(new Table("DONE").row(action), d);
        return ExitCode.SUCCESS.code();
    }
}
