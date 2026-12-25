package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.S7Client;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 clock}. */
@Command(name = "clock", description = "Show the clock of a CPU, or set it with --set.")
public final class ClockCommand extends ChangeCommand {

    @Option(names = "--set", paramLabel = "TIME", description = "now, or a time such as 2026-12-23T14:30:00. The CPU has no "
            + "time zone: now is the local time of this computer.")
    private String set;

    /** Makes the command. */
    public ClockCommand(Console console) {
        super(console);
    }

    private LocalDateTime time() {
        try {
            return set.equals("now") ? LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS) : LocalDateTime.parse(set);
        } catch (DateTimeParseException e) {
            throw new CliException(ExitCode.USAGE, "--set needs now, or a time such as 2026-12-23T14:30:00");
        }
    }

    @Override
    int run(S7Client client) {
        LocalDateTime wanted = set == null ? null : time();
        LocalDateTime clock = await(client.readClock());
        if (wanted != null) {
            String change = "set the clock to " + wanted + ", clock before " + clock;
            if (!change("clock", new SafetyGate.Change(change, null, null, null, null), () -> client.setClock(wanted))) {
                return ExitCode.SUCCESS.code();
            }
            clock = await(client.readClock());
        }
        Map<String, Object> d = document("clock");
        d.put("host", host());
        d.put("clock", clock.toString());
        emit(new Table("CLOCK").row(clock), d);
        return ExitCode.SUCCESS.code();
    }
}
