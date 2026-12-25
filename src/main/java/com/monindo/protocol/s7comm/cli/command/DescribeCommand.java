package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.json.Json;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.ArgSpec;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Model.OptionSpec;
import picocli.CommandLine.Model.PositionalParamSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** {@code s7 describe}: the commands for a program or an agent, from the model of the command line itself. */
@Command(name = "describe", description = "Describe every command, its options, the exit codes and the limits in JSON, for "
        + "programs and agents.")
public final class DescribeCommand implements Callable<Integer> {

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
    private boolean help;

    @Spec
    private CommandSpec spec;

    private final Console console;

    /** Makes the command. */
    public DescribeCommand(Console console) {
        this.console = console;
    }

    @Override
    public Integer call() {
        Map<String, Object> d = BaseCommand.document("describe");
        d.put("version", RootCommand.version());
        d.putAll(command("s7", spec.root()));
        List<Object> codes = new ArrayList<>();
        for (ExitCode c : ExitCode.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", c.code());
            m.put("name", c.name().toLowerCase(Locale.ROOT).replace('_', '-'));
            m.put("meaning", c.meaning());
            codes.add(m);
        }
        d.put("exitCodes", codes);
        List<Object> limits = new ArrayList<>();
        for (Limits.Row r : Limits.ROWS) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("item", r.item());
            m.put("value", r.value());
            m.put("range", r.range().isEmpty() ? null : r.range());
            limits.add(m);
        }
        d.put("limits", limits);
        console.data().accept(Json.write(d, true) + System.lineSeparator());
        return ExitCode.SUCCESS.code();
    }

    /** The name comes from the parent: a command can have another name there than its own. */
    private static Map<String, Object> command(String name, CommandSpec c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("command", name);
        m.put("description", text(c.usageMessage().description()));
        m.put("changesCpu", c.mixins().values().stream().anyMatch(x -> x.userObject() instanceof SafetyGate));
        m.put("outputs", c.userObject() instanceof BaseCommand ? List.of("table", "json") : List.of());
        List<Object> parameters = new ArrayList<>();
        for (PositionalParamSpec p : c.positionalParameters()) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("label", p.paramLabel());
            e.put("arity", p.arity().toString());
            value(e, p);
            parameters.add(e);
        }
        m.put("parameters", parameters);
        List<Object> options = new ArrayList<>();
        for (OptionSpec o : c.options()) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("names", List.of(o.names()));
            e.put("label", o.arity().max() == 0 ? null : o.paramLabel());
            value(e, o);
            options.add(e);
        }
        m.put("options", options);
        Map<String, Object> commands = new TreeMap<>();
        c.subcommands().forEach((key, sub) -> commands.put(key, command(name + " " + key, sub.getCommandSpec())));
        m.put("commands", List.copyOf(commands.values()));
        return m;
    }

    private static void value(Map<String, Object> m, ArgSpec a) {
        if (a.type().isEnum()) {
            m.put("values", Arrays.stream(a.type().getEnumConstants())
                    .map(v -> v.toString().toLowerCase(Locale.ROOT)).toList());
        }
        m.put("default", a.defaultValue());
        m.put("required", a.required());
        m.put("description", text(a.description()).replace("${DEFAULT-VALUE}", String.valueOf(a.defaultValue())));
    }

    private static String text(String[] lines) {
        return String.join(" ", lines).strip();
    }
}
