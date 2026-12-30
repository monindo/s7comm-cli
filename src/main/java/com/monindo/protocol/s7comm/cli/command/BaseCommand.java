package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.output.Table;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import picocli.CommandLine.Option;

/** What every command has: the help, the output format and the console. */
abstract class BaseCommand implements Callable<Integer> {

    /** The output formats. */
    enum Format { TABLE, JSON }

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
    private boolean help;

    @Option(names = {"-o", "--output"}, paramLabel = "FORMAT",
            description = "table or json. Default: table on a terminal, else json.")
    private Format output;

    private final Console console;

    BaseCommand(Console console) {
        this.console = console;
    }

    final Console console() {
        return console;
    }

    /** Writes its result as another command does. */
    final void like(BaseCommand other) {
        output = other.output;
    }

    final boolean json() {
        return output == null ? !console.terminal() : output == Format.JSON;
    }

    /** Writes the result: the table for a person, or the document for a program. */
    final void emit(Table table, Map<String, Object> document) {
        if (json()) {
            console.data().accept(Json.write(document, true) + System.lineSeparator());
        } else {
            console.data().accept(table.render());
        }
    }

    /** A JSON document with its schema first. */
    static Map<String, Object> document(String command) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", "s7comm-cli/" + command + "/1");
        return m;
    }

    static int code(int failed, int all) {
        return (failed == 0 ? ExitCode.SUCCESS : failed < all ? ExitCode.PARTIAL : ExitCode.DEVICE_ERROR).code();
    }
}
