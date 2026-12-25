package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code s7 read}. */
@Command(name = "read", description = "Read one address or more, for example DB1.DBD4:REAL M10.2 DB1.DBB10:STRING[20].")
public final class ReadCommand extends CpuTarget {

    @Parameters(index = "1..*", arity = "1..*", paramLabel = "ADDRESS", description = "The addresses with their types, or their names in "
            + "the site profile.")
    private List<String> addresses;

    /** Makes the command. */
    public ReadCommand(Console console) {
        super(console);
    }

    @Override
    int run(S7Client client) {
        List<ReadResult> results = readAll(client, addresses.stream().map(this::address).toList());
        boolean names = !target().addresses().isEmpty();
        Table table = names ? new Table("NAME", "ADDRESS", "TYPE", "VALUE") : new Table("ADDRESS", "TYPE", "VALUE");
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            ReadResult r = results.get(i);
            String name = Addresses.name(target(), addresses.get(i));
            if (names) {
                table.row(name, r.address(), r.address().type(), Addresses.text(r));
            } else {
                table.row(r.address(), r.address().type(), Addresses.text(r));
            }
            values.add(Addresses.json(name, r));
        }
        Map<String, Object> d = document("read");
        d.put("host", host());
        d.put("values", values);
        emit(table, d);
        return code((int) results.stream().filter(r -> !r.isSuccess()).count(), results.size());
    }
}
