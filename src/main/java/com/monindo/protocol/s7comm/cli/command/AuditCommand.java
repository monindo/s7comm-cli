package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.output.Table;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 audit}. */
@Command(name = "audit", description = "Show the changes that this command sent, from its audit trail.")
public final class AuditCommand extends BaseCommand {

    @Option(names = "--audit-file", paramLabel = "FILE", description = "The audit trail. Default: S7_AUDIT_FILE, or "
            + "audit.jsonl in the state directory.")
    private Path file;

    @Option(names = "--count", description = "The number of lines, from the last one. Default: ${DEFAULT-VALUE}.",
            defaultValue = "50")
    private int count;

    /** Makes the command. */
    public AuditCommand(Console console) {
        super(console);
    }

    @Override
    public Integer call() {
        if (count < 1) {
            throw new CliException(ExitCode.USAGE, "--count must be 1 or more");
        }
        Path from = file != null ? file : console().env("S7_AUDIT_FILE").map(Path::of)
                .orElseGet(() -> Dirs.of(console()).audit());
        List<Map<String, Object>> lines = AuditTrail.read(from);
        lines = lines.subList(Math.max(0, lines.size() - count), lines.size());
        Table table = new Table("TIME", "SESSION", "VIA", "HOST", "CHANGE", "RESULT");
        lines.forEach(l -> table.row(l.get("time"), l.get("session"), l.get("via"), l.get("host"), l.get("change"),
                l.get("result")));
        Map<String, Object> d = document("audit-log");
        d.put("file", from.toString());
        d.put("lines", lines);
        emit(table, d);
        return ExitCode.SUCCESS.code();
    }
}
