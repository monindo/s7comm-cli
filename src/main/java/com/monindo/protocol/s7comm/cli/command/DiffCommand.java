package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.client.S7Client;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 diff}. */
@Command(name = "diff", description = "Compare two snapshots, or a snapshot with a CPU. It only reads.")
public final class DiffCommand extends BaseCommand {

    @Parameters(index = "0", paramLabel = "SNAPSHOT", description = "The first snapshot.")
    private Path first;

    @Parameters(index = "1", paramLabel = "OTHER", description = "The second snapshot, or a CPU with --live.")
    private String second;

    @Option(names = "--live", description = "OTHER is a CPU: read there the addresses of the first snapshot.")
    private boolean live;

    @Mixin
    private CpuOptions options;

    /** Makes the command. */
    public DiffCommand(Console console) {
        super(console);
    }

    private Snapshot other(Snapshot a) {
        if (!live) {
            return Snapshot.read(Path.of(second));
        }
        if (a.values().stream().anyMatch(v -> v.address() == null)) {
            throw new CliException(ExitCode.USAGE, "the snapshot has variables by name: use s7 plus diff");
        }
        Target target = options.target(console(), second);
        Map<S7Address, String> wanted = new LinkedHashMap<>();
        a.values().forEach(v -> wanted.put(v.address(), v.name()));
        try (S7Client client = target.builder().build()) {
            return Snapshot.take(client, second, wanted);
        }
    }

    @Override
    public Integer call() {
        Snapshot a = Snapshot.read(first);
        return show(this, a, other(a));
    }

    /** Writes the differences. */
    static int show(BaseCommand command, Snapshot a, Snapshot b) {
        Comparison c = new Comparison(a, b);
        Map<String, Object> d = document("diff");
        d.put("before", a.time());
        d.put("after", b.time());
        d.put("changes", c.changes());
        command.emit(c.table(), d);
        return (c.failed() == 0 ? ExitCode.SUCCESS : ExitCode.PARTIAL).code();
    }
}
