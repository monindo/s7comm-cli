package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.S7Client;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 snapshot}. */
@Command(name = "snapshot", description = "Save the identity and the values of a CPU. It only reads. The values come from "
        + "several messages: they are not of one instant.")
public final class SnapshotCommand extends CpuTarget {

    @Parameters(index = "1..*", arity = "0..*", paramLabel = "ADDRESS", description = "The addresses, or their names in the "
            + "site profile. Default: every address of the CPU in the site profile.")
    private List<String> addresses = List.of();

    @Option(names = "--data-blocks", description = "Also read each data block in full, as octets. The CPU must be able to "
            + "list its blocks.")
    private boolean dataBlocks;

    @Option(names = "--file", paramLabel = "FILE", description = "The new file to write. Without it: standard output. It "
            + "never replaces a file.")
    private Path file;

    /** Makes the command. */
    public SnapshotCommand(Console console) {
        super(console);
    }

    @Override
    int run(S7Client client) throws IOException {
        absent(file);
        Map<S7Address, String> wanted = Snapshot.selection(target(), addresses.isEmpty()
                ? List.copyOf(target().addresses().keySet()) : addresses);
        if (wanted.isEmpty() && !dataBlocks) {
            throw new CliException(ExitCode.USAGE, "nothing to read: give addresses, --data-blocks, or a site profile that "
                    + "names addresses");
        }
        if (dataBlocks) {
            Snapshot.dataBlocks(client).forEach(wanted::putIfAbsent);
        }
        Snapshot s = Snapshot.take(client, host(), wanted);
        Table table = new Table("NAME", "ADDRESS", "VALUE");
        s.values().forEach(v -> table.row(v.name(), v.address(), v.error() == null ? v.value() : "error: " + v.error()));
        return write(this, s, table, file);
    }

    /** Stops when the file of a new snapshot exists. */
    static void absent(Path file) {
        if (file != null && Files.exists(file)) {
            throw new CliException(ExitCode.USAGE, "the file exists: " + file);
        }
    }

    /** Writes a snapshot to its file, or to the standard output without one. */
    static int write(BaseCommand command, Snapshot s, Table table, Path file) throws IOException {
        if (file == null) {
            command.emit(table, s.json());
        } else {
            SecureFiles.write(file, Json.write(s.json(), true) + "\n");
            Map<String, Object> d = document("snapshot-file");
            d.put("file", file.toString());
            d.put("values", s.values().size());
            d.put("failed", s.failed());
            command.emit(new Table("FILE", "VALUES", "FAILED").row(file, s.values().size(), s.failed()), d);
        }
        return code(s.failed(), s.values().size());
    }
}
