package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.ConnectionInfo;
import com.monindo.protocol.s7comm.client.S7Client;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 probe}: the slots that accept a connection. */
@Command(name = "probe", description = "Find the slot of a CPU: open one connection after the other, and show what the CPU "
        + "grants. It reads and changes nothing.")
public final class ProbeCommand extends CpuTarget {

    @Option(names = "--max-slot", description = "The last slot to try, 0 to 31. Default: ${DEFAULT-VALUE}.",
            defaultValue = "4")
    private int maxSlot;

    /** Makes the command. */
    public ProbeCommand(Console console) {
        super(console);
    }

    @Override
    int run(S7Client unused) {
        Table table = new Table("SLOT", "CONNECTION", "PDU", "JOBS");
        List<Object> slots = new ArrayList<>();
        int open = 0;
        for (int s = 0; s <= Math.min(maxSlot, 31); s++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("slot", s);
            try (S7Client client = target().slot(s).builder().build()) {
                ConnectionInfo info = await(client.connect());
                open++;
                table.row(s, "accepted", info.pduLength(), info.parallelJobs());
                row.put("accepted", true);
                row.put("pduLength", info.pduLength());
                row.put("parallelJobs", info.parallelJobs());
            } catch (S7Exception e) {
                table.row(s, e.getMessage());
                row.put("accepted", false);
                row.put("error", e.getMessage());
            }
            slots.add(row);
        }
        Map<String, Object> d = document("probe");
        d.put("host", host());
        d.put("slots", slots);
        emit(table, d);
        return (open > 0 ? ExitCode.SUCCESS : ExitCode.NO_ANSWER).code();
    }
}
