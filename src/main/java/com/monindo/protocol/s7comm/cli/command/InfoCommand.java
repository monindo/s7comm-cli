package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.MalformedMessageException;
import com.monindo.protocol.s7comm.S7ErrorException;
import com.monindo.protocol.s7comm.S7ItemException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.ConnectionInfo;
import com.monindo.protocol.s7comm.client.S7Client;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Supplier;
import picocli.CommandLine.Command;

/** {@code s7 info}: what a CPU says about itself. */
@Command(name = "info", description = "Show the identity, the state, the protection and the clock of a CPU. An S7-1200 or "
        + "S7-1500 refuses most of them.")
public final class InfoCommand extends CpuTarget {

    private final Table table = new Table("PROPERTY", "VALUE");
    private final Map<String, Object> document = document("info");
    private final Map<String, Object> errors = new LinkedHashMap<>();
    private int asked;

    /** Makes the command. */
    public InfoCommand(Console console) {
        super(console);
    }

    private <T> void ask(String name, Supplier<CompletionStage<T>> request, Function<T, Map<String, Object>> values) {
        asked++;
        try {
            values.apply(await(request.get())).forEach((k, v) -> {
                table.row(k, v);
                document.put(k, v);
            });
        } catch (S7ErrorException | S7ItemException | MalformedMessageException e) {
            table.row(name, "error: " + e.getMessage());
            errors.put(name, e.getMessage());
        }
    }

    @Override
    int run(S7Client client) {
        ConnectionInfo c = await(client.connect());
        document.put("host", host());
        document.put("pduLength", c.pduLength());
        table.row("pduLength", c.pduLength());
        ask("identity", client::identity, Snapshot::identity);
        ask("state", client::cpuState, s -> Map.of("state", s.toString()));
        ask("protection", client::protection, p -> Map.of("protectionLevel", p.validLevel()));
        ask("clock", client::readClock, t -> Map.of("clock", t.toString()));
        if (!errors.isEmpty()) {
            document.put("errors", errors);
        }
        emit(table, document);
        return code(errors.size(), asked);
    }
}
