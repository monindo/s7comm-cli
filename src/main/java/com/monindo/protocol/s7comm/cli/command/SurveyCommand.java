package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionClosedException;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7TimeoutException;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.S7Client;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 survey}: what some CPUs say about themselves. It has no search: S7 has no message that finds a CPU. */
@Command(name = "survey", description = "Read the identity, the state and the protection of several CPUs. It only reads, and "
        + "only the CPUs that you give or that the site profile lists: it does not search a network.")
public final class SurveyCommand extends BaseCommand {

    @Parameters(index = "0..*", arity = "0..*", paramLabel = "HOST", description = "The CPUs. Default: every CPU of the site "
            + "profile.")
    private List<String> hosts = List.of();

    @Mixin
    private CpuOptions options;

    @Option(names = "--snapshots", paramLabel = "DIR", description = "Also save the named addresses and variables of each CPU, "
            + "one new file for each, in this directory.")
    private Path snapshots;

    /** Makes the command. */
    public SurveyCommand(Console console) {
        super(console);
    }

    /** One question. A refusal is a part of the result; without an answer there is no result. */
    private static void ask(Map<String, Object> row, Map<String, Object> errors, String name,
            Supplier<Map<String, Object>> question) {
        try {
            row.putAll(question.get());
        } catch (S7TimeoutException | ConnectionClosedException e) {
            throw e;
        } catch (S7Exception e) {
            errors.put(name, e.getMessage());
        }
    }

    private static void byAddress(Map<String, Object> row, S7Client client) {
        Map<String, Object> errors = new LinkedHashMap<>();
        row.put("pduLength", CpuTarget.await(client.connect()).pduLength());
        ask(row, errors, "identity", () -> Snapshot.identity(CpuTarget.await(client.identity())));
        ask(row, errors, "state", () -> Map.of("state", CpuTarget.await(client.cpuState()).toString()));
        ask(row, errors, "protection", () -> Map.of("protectionLevel", CpuTarget.await(client.protection()).validLevel()));
        if (!errors.isEmpty()) {
            row.put("refused", errors);
        }
    }

    private static Map<String, Object> byName(Connections.Named n) {
        Map<String, Object> m = new LinkedHashMap<>();
        Map<String, Object> errors = new LinkedHashMap<>();
        m.put("security", PlusSession.word(n.target().plus().security()));
        ask(m, errors, "identity", () -> Snapshot.identity(CpuTarget.await(n.client().identity())));
        ask(m, errors, "state", () -> Map.of("state", CpuTarget.await(n.client().cpuState()).toString()));
        if (!errors.isEmpty()) {
            m.put("refused", errors);
        }
        return m;
    }

    private Path file(int number, String host, String end) {
        return snapshots.resolve(number + "-" + host.replaceAll("[^A-Za-z0-9_-]", "_") + end);
    }

    private void save(Path file, Snapshot s) {
        try {
            SecureFiles.write(file, Json.write(s.json(), true) + "\n");
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "cannot write " + file + ": " + SecureFiles.reason(e));
        }
    }

    private boolean cpu(Connections all, int number, String host, Map<String, Object> row) {
        List<Object> files = new ArrayList<>();
        Map<String, Object> errors = new LinkedHashMap<>();
        try {
            Connections.Classic c = all.classic(host);
            byAddress(row, c.client());
            if (snapshots != null && !c.target().addresses().isEmpty()) {
                Map<S7Address, String> wanted = Snapshot.selection(c.target(), List.copyOf(c.target().addresses().keySet()));
                Path f = file(number, host, ".json");
                save(f, Snapshot.take(c.client(), host, wanted));
                files.add(f.toString());
            }
        } catch (S7Exception | IllegalArgumentException e) {
            errors.put("byAddress", e.getMessage());
        }
        if (all.usable(host)) {
            try {
                Connections.Named n = all.named(host);
                row.put("byName", byName(n));
                if (snapshots != null && !n.variables().isEmpty()) {
                    Map<String, String> wanted = new LinkedHashMap<>();
                    n.variables().forEach((name, variable) -> wanted.put(variable, name));
                    Path f = file(number, host, "-names.json");
                    save(f, Snapshot.take(n.client(), host, wanted));
                    files.add(f.toString());
                }
            } catch (S7Exception | IllegalArgumentException e) {
                errors.put("byName", e.getMessage());
            }
        }
        if (snapshots != null) {
            row.put("files", files);
        }
        if (!errors.isEmpty()) {
            row.put("errors", errors);
        }
        return errors.isEmpty();
    }

    @Override
    public Integer call() {
        Table table = new Table("CPU", "ORDER NUMBER", "FIRMWARE", "STATE", "PROTECTION", "BY NAME", "ERROR");
        List<Object> rows = new ArrayList<>();
        int failed = 0;
        try (Connections all = new Connections(console(), options)) {
            List<String> wanted = hosts.isEmpty() ? all.profile().map(p -> List.copyOf(p.cpus().keySet())).orElse(List.of())
                    : hosts.stream().distinct().toList();
            if (wanted.isEmpty() || wanted.size() > Limits.SURVEY_CPUS) {
                throw new CliException(ExitCode.USAGE, "give 1 to " + Limits.SURVEY_CPUS + " CPUs, or a site profile that "
                        + "lists them");
            }
            for (int i = 0; snapshots != null && i < wanted.size(); i++) {
                SnapshotCommand.absent(file(i + 1, wanted.get(i), ".json"));
                SnapshotCommand.absent(file(i + 1, wanted.get(i), "-names.json"));
            }
            for (int i = 0; i < wanted.size(); i++) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("cpu", wanted.get(i));
                failed += cpu(all, i + 1, wanted.get(i), row) ? 0 : 1;
                rows.add(row);
                Map<?, ?> named = row.get("byName") instanceof Map<?, ?> m ? m : Map.of();
                table.row(wanted.get(i), first(row, named, "orderNumber"), first(row, named, "firmware"),
                        first(row, named, "state"), row.get("protectionLevel"), named.get("security"), row.get("errors"));
            }
        }
        Map<String, Object> d = document("survey");
        d.put("cpus", rows);
        emit(table, d);
        return failed == rows.size() ? ExitCode.NO_ANSWER.code() : code(failed, rows.size());
    }

    private static Object first(Map<String, Object> row, Map<?, ?> named, String key) {
        return row.get(key) != null ? row.get(key) : named.get(key);
    }
}
