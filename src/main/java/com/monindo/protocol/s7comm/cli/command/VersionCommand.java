package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.output.Table;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;

/** {@code s7 version}. */
@Command(name = "version", description = "Show the versions of the command, of its libraries and of Java.")
public final class VersionCommand extends BaseCommand {

    /** Makes the command. */
    public VersionCommand(Console console) {
        super(console);
    }

    @Override
    public Integer call() {
        Map<String, Object> d = document("version");
        d.put("cli", RootCommand.version());
        Map<String, Object> libraries = new LinkedHashMap<>();
        for (String part : List.of("common", "client", "server")) {
            libraries.put("s7comm-" + part, RootCommand.version(part));
        }
        d.put("libraries", libraries);
        String java = "Java " + Runtime.version() + ", " + System.getProperty("os.name") + " "
                + System.getProperty("os.arch");
        d.put("runtime", java);
        Table table = new Table("PART", "VERSION").row("s7", RootCommand.version());
        libraries.forEach(table::row);
        emit(table.row("runtime", java), d);
        return ExitCode.SUCCESS.code();
    }
}
