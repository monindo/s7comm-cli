package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7SymbolException;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.client.WriteNotVerifiedException;
import com.monindo.protocol.s7comm.client.plus.BrowsePage;
import com.monindo.protocol.s7comm.client.plus.CpuCertificate;
import com.monindo.protocol.s7comm.client.plus.DataBlock;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.SessionInfo;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import com.monindo.protocol.s7comm.client.plus.SymbolListener;
import com.monindo.protocol.s7comm.client.plus.SymbolNode;
import com.monindo.protocol.s7comm.client.plus.SymbolResult;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/** {@code s7 plus}: the commands of S7comm-plus, with the names of the variables and TLS. */
public final class PlusCommands {

    private PlusCommands() {
    }

    /** Makes the command with its subcommands. */
    public static CommandLine create(Console console) {
        CommandLine plus = new CommandLine(new Group());
        for (Object c : new Object[] {new Info(console), new Certificate(console), new Symbols(console), new Browse(console), new Read(console), new Write(console),
            new Watch(console), new Cpu(console), new PlusSnapshot(console), new PlusDiff(console), new PlusSimCommand(console)}) {
            plus.addSubcommand(c);
        }
        return plus;
    }

    /** The group itself: it shows its help. */
    @Command(name = "plus", mixinStandardHelpOptions = false, synopsisSubcommandLabel = "COMMAND",
            description = "Read and write an S7-1200 or S7-1500 over S7comm-plus: variables by name, in optimized data blocks "
                    + "too. TLS needs firmware V4.3 or V2.9; older firmware needs --weakest-security.")
    static final class Group implements Callable<Integer> {

        @Spec
        private CommandSpec spec;

        @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
        private boolean help;

        @Override
        public Integer call() {
            spec.commandLine().usage(spec.commandLine().getErr());
            return ExitCode.USAGE.code();
        }
    }

    private static String text(S7Value v) {
        return ValueText.text(v.elements().size(), v);
    }

    private static Object plain(S7Value v) {
        return ValueText.json(v.elements().size(), v);
    }

    /** A value, with its name on the command line and its name in the CPU. */
    private static Map<String, Object> json(String given, SymbolResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", given);
        m.put("variable", r.name());
        if (r.isSuccess()) {
            m.put("type", r.value().type().toString());
            m.put("value", plain(r.value()));
        } else {
            m.put("error", r.failure().orElseThrow().getMessage());
            Addresses.hints(m, r.failure().orElseThrow());
        }
        return m;
    }

    private static String shown(SymbolResult r) {
        return r.isSuccess() ? text(r.value()) : "error: " + r.failure().orElseThrow().getMessage();
    }

    /** {@code s7 plus info}. */
    @Command(name = "info", description = "Show the session, the identity, the state and the clock of a CPU.")
    static final class Info extends PlusTarget {

        Info(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) {
            SessionInfo s = CpuTarget.await(client.connect());
            Map<String, Object> d = document("plus-info");
            d.put("host", host());
            d.put("security", PlusSession.word(s.security()));
            d.put("tls", s.tlsVersion());
            d.put("certificateSha256", s.certificateSha256());
            d.put("access", s.access().toString());
            d.put("hasProject", s.hasProject());
            Map<String, Object> errors = new LinkedHashMap<>();
            try {
                CpuIdentity i = CpuTarget.await(client.identity());
                d.putAll(Snapshot.identity(i));
            } catch (S7Exception e) {
                errors.put("identity", e.getMessage());
            }
            try {
                d.put("state", CpuTarget.await(client.cpuState()).toString());
            } catch (S7Exception e) {
                errors.put("state", e.getMessage());
            }
            try {
                d.put("clock", CpuTarget.await(client.readClock()).toString());
            } catch (S7Exception e) {
                errors.put("clock", e.getMessage());
            }
            s.certificate().ifPresent(c -> d.put("certificateEnds", c.notAfter().toString()));
            Table t = new Table("PROPERTY", "VALUE");
            d.forEach((k, v) -> {
                if (!k.equals("schema") && !k.equals("host")) {
                    t.row(k, v);
                }
            });
            errors.forEach((k, v) -> t.row(k, "error: " + v));
            if (!errors.isEmpty()) {
                d.put("errors", errors);
            }
            emit(t, d);
            return errors.isEmpty() ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
        }
    }

    /** {@code s7 plus certificate}. */
    @Command(name = "certificate", description = "Show the certificate of a CPU, for a person to compare it. It trusts nothing, "
            + "and sends no password.")
    static final class Certificate extends PlusTarget {

        Certificate(Console console) {
            super(console);
        }

        @Override
        boolean connects() {
            return false;
        }

        @Override
        int run(S7PlusClient client) {
            CpuCertificate c = CpuTarget.await(client.readCertificate());
            Map<String, Object> d = document("plus-certificate");
            d.put("host", host());
            d.put("sha256", c.sha256());
            d.put("subject", c.certificate().getSubjectX500Principal().getName());
            d.put("issuer", c.certificate().getIssuerX500Principal().getName());
            d.put("notBefore", c.notBefore().toString());
            d.put("notAfter", c.notAfter().toString());
            Table t = new Table("PROPERTY", "VALUE");
            d.forEach((k, v) -> {
                if (!k.equals("schema") && !k.equals("host")) {
                    t.row(k, v);
                }
            });
            emit(t, d);
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 plus browse}. */
    @Command(name = "browse", description = "List the names one level at a time: the data blocks and the tags, then what is in "
            + "a data block, a structure or an array of structures.")
    static final class Browse extends PlusTarget {

        @Parameters(index = "1", arity = "0..1", paramLabel = "NAME", description = "What to look into. Default: the CPU.")
        private String parent = "";

        Browse(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) {
            Table t = new Table("NAME", "KIND", "TYPE");
            List<Object> all = new ArrayList<>();
            OptionalInt from = OptionalInt.of(0);
            while (from.isPresent()) {
                BrowsePage page = CpuTarget.await(client.browse(parent.isEmpty() ? "" : variable(parent), from.getAsInt()));
                for (SymbolNode n : page.nodes()) {
                    String kind = n.kind().name().toLowerCase(Locale.ROOT).replace('_', ' ');
                    t.row(n.name(), kind, n.typeText());
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", n.name());
                    m.put("kind", kind);
                    m.put("type", n.typeText());
                    m.put("hasEntries", n.kind().hasEntries());
                    all.add(m);
                }
                from = page.next();
            }
            Map<String, Object> d = document("plus-browse");
            d.put("host", host());
            d.put("nodes", all);
            emit(t, d);
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 plus symbols}. */
    @Command(name = "symbols", description = "List the variables with their types: those of one data block, or all.")
    static final class Symbols extends PlusTarget {

        @Parameters(index = "1", arity = "0..1", paramLabel = "BLOCK", description = "The name of a data block. Default: every "
                + "data block and the tags.")
        private String block;

        @Option(names = "--blocks", description = "List the data blocks only.")
        private boolean blocks;

        Symbols(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) {
            List<Object> all = new ArrayList<>();
            Table t = blocks ? new Table("NUMBER", "NAME", "LOADED") : new Table("NAME", "TYPE");
            if (blocks) {
                for (DataBlock b : CpuTarget.await(client.dataBlocks())) {
                    t.row(b.number(), b.name(), b.loaded());
                    all.add(Map.of("number", b.number(), "name", b.name(), "loaded", b.loaded()));
                }
            } else {
                for (Symbol s : CpuTarget.await(block == null ? client.symbols() : client.symbols(block))) {
                    t.row(s.name(), s.typeText());
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", s.name());
                    m.put("type", s.typeText());
                    all.add(m);
                }
            }
            Map<String, Object> d = document("plus-symbols");
            d.put("host", host());
            d.put(blocks ? "blocks" : "symbols", all);
            emit(t, d);
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 plus read}. */
    @Command(name = "read", description = "Read one variable or more by name, for example Tank.level. Put quotes around a name "
            + "with a dot or a space: '\"Tank 1\".level'.")
    static final class Read extends PlusTarget {

        @Parameters(index = "1..*", arity = "1..*", paramLabel = "NAME", description = "The names of the variables.")
        private List<String> names;

        Read(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) {
            List<SymbolResult> results = CpuTarget.readNames(client, names.stream().map(this::variable).toList());
            if (results.stream().allMatch(x -> x.failure().filter(S7SymbolException.class::isInstance).isPresent())) {
                throw results.get(0).failure().orElseThrow(); // Nothing to show: the names are wrong.
            }
            Table t = new Table("NAME", "TYPE", "VALUE");
            List<Object> values = new ArrayList<>();
            for (int i = 0; i < results.size(); i++) {
                SymbolResult r = results.get(i);
                t.row(names.get(i), r.isSuccess() ? r.value().type() : "", shown(r));
                values.add(PlusCommands.json(names.get(i), r));
            }
            Map<String, Object> d = document("plus-read");
            d.put("host", host());
            d.put("values", values);
            emit(t, d);
            return code((int) results.stream().filter(r -> !r.isSuccess()).count(), results.size());
        }
    }

    /** {@code s7 plus write}. */
    @Command(name = "write", description = "Write one variable by name. It reads the value before, asks for a confirmation, "
            + "writes, and reads the value at once. A negative value goes after --.")
    static final class Write extends PlusTarget {

        /** So many values fit in one request with every data type but a text. */
        private static final int ONE_REQUEST = 20;

        @Parameters(index = "1", paramLabel = "NAME", description = "The name of the variable.")
        private String name;

        @Parameters(index = "2..*", arity = "1..*", paramLabel = "VALUE", description = "The value; one for each element of "
                + "an array.")
        private List<String> values;

        @Mixin
        private SafetyGate gate;

        @Mixin
        private ProgramCheck program;

        Write(Console console) {
            super(console);
        }

        @Override
        boolean unchecked() {
            return program.unchecked();
        }

        /** Writes and reads with nothing between. The values of a long array do not fit in one request. */
        private static CompletionStage<Void> verified(S7PlusClient client, Symbol s, S7Value value,
                AtomicReference<S7Value> after) {
            if (s.count() > ONE_REQUEST) {
                return client.write(s, value);
            }
            return client.writeVerified(s, value).thenAccept(after::set).exceptionally(e -> {
                Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
                if (cause instanceof WriteNotVerifiedException w) {
                    after.set(w.readBack().orElse(null)); // The CPU confirmed the write.
                    return null;
                }
                throw cause instanceof RuntimeException r ? r : new CompletionException(cause);
            });
        }

        @Override
        int run(S7PlusClient client) {
            Symbol s = CpuTarget.await(client.symbol(variable(name)));
            S7Value value = ValueText.parse(s.name(), s.type(), s.count(), values);
            S7Value before = CpuTarget.await(client.read(s));
            SafetyGate.Change change = new SafetyGate.Change("write " + s.name() + ", value " + text(value)
                    + ", value before " + text(before), null, s, plain(before), plain(value));
            if (!gate.confirm(console(), target(), List.of(change))) {
                return ExitCode.SUCCESS.code();
            }
            AtomicReference<S7Value> read = new AtomicReference<>();
            gate.send(console(), "plus write", target(), change, () -> verified(client, s, value, read));
            S7Value after = read.get() != null ? read.get() : CpuTarget.await(client.read(s));
            Map<String, Object> d = document("plus-write");
            d.put("host", host());
            d.put("name", name);
            d.put("variable", s.name());
            d.put("before", plain(before));
            d.put("sent", plain(value));
            d.put("after", plain(after));
            emit(new Table("NAME", "BEFORE", "SENT", "AFTER").row(s.name(), text(before), text(value), text(after)), d);
            if (!after.equals(value)) {
                console().note().accept("s7: the value after the write is another one: the program of the CPU can have "
                        + "changed it");
            }
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 plus watch}. */
    @Command(name = "watch", description = "Show the values, then each change that the CPU sends. One line for each change; "
            + "with json, one document on each line.")
    static final class Watch extends PlusTarget {

        @Parameters(index = "1..*", arity = "1..*", paramLabel = "NAME", description = "The names of the variables.")
        private List<String> names;

        @Option(names = "--interval", description = "How often the CPU looks for changes. Default: ${DEFAULT-VALUE}.",
                defaultValue = "1s")
        private String interval;

        @Option(names = "--for", paramLabel = "DURATION", description = "Stop after this time. Default: ${DEFAULT-VALUE}.",
                defaultValue = "1h")
        private String duration;

        @Option(names = "--count", description = "Stop after this number of changes. Default: no limit.",
                defaultValue = "0")
        private int count;

        Watch(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) throws InterruptedException {
            Duration every = WatchCommand.parse("--interval", interval);
            Duration length = WatchCommand.parse("--for", duration);
            CountDownLatch end = new CountDownLatch(count > 0 ? count : 1);
            Map<String, String> given = new LinkedHashMap<>();
            names.forEach(n -> given.put(variable(n), n));
            CpuTarget.await(client.subscribe(List.copyOf(given.keySet()), every, new SymbolListener() {
                @Override
                public void changed(SymbolResult r) {
                    if (count > 0 && end.getCount() == 0) {
                        return;
                    }
                    line(given.getOrDefault(r.name(), r.name()), r);
                    if (count > 0) {
                        end.countDown();
                    }
                }

                @Override
                public void failed(S7Exception failure) {
                    console().note().accept("s7: " + Text.oneLine(failure.getMessage()));
                }

                @Override
                public void restarted() {
                    console().note().accept("s7: the CPU sends the values again");
                }

                @Override
                public void dropped(int count) {
                    console().note().accept("s7: " + count + " older value(s) not shown: the output is too slow");
                }
            }));
            if (!end.await(length.toMillis(), TimeUnit.MILLISECONDS) && count > 0) {
                console().note().accept("s7: the time is over before " + count + " changes");
            }
            return ExitCode.SUCCESS.code();
        }

        private void line(String name, SymbolResult r) {
            String time = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
            if (json()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("time", time);
                m.putAll(PlusCommands.json(name, r));
                console().data().accept(Json.write(m, false) + System.lineSeparator());
            } else {
                console().data().accept(time + "  " + Text.escape(name + "  " + shown(r)) + System.lineSeparator());
            }
        }
    }

    /** {@code s7 plus snapshot}. */
    @Command(name = "snapshot", description = "Save the identity and the values of variables. It only reads. The values come "
            + "from several messages: they are not of one instant.")
    static final class PlusSnapshot extends PlusTarget {

        @Parameters(index = "1..*", arity = "0..*", paramLabel = "NAME", description = "The names of the variables. Default: "
                + "every variable of the CPU in the site profile.")
        private List<String> names = List.of();

        @Option(names = "--all", description = "Read every variable of the CPU.")
        private boolean all;

        @Option(names = "--file", paramLabel = "FILE", description = "The new file to write. Without it: standard output. It "
                + "never replaces a file.")
        private Path file;

        PlusSnapshot(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) throws IOException {
            SnapshotCommand.absent(file);
            Map<String, String> wanted = new LinkedHashMap<>();
            for (String n : names.isEmpty() ? variables().keySet() : names) {
                // The snapshot has the name that the CPU gives: two ways to write a name are one variable.
                wanted.put(Snapshot.symbol(client, variable(n)).map(Symbol::name).orElse(variable(n)), nameOf(n));
            }
            if (all) {
                CpuTarget.await(client.symbols()).forEach(s -> wanted.putIfAbsent(s.name(), null));
            }
            if (wanted.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "nothing to read: give names, --all, or a site profile that names "
                        + "variables");
            }
            Snapshot s = Snapshot.take(client, host(), wanted);
            Table table = new Table("NAME", "VARIABLE", "VALUE");
            s.values().forEach(v -> table.row(v.name(), v.variable().name(), v.error() == null ? v.value()
                    : "error: " + v.error()));
            return SnapshotCommand.write(this, s, table, file);
        }
    }

    /** {@code s7 plus diff}. */
    @Command(name = "diff", description = "Compare a snapshot of variables with a CPU. It only reads.")
    static final class PlusDiff extends PlusTarget {

        @Parameters(index = "1", paramLabel = "SNAPSHOT", description = "A file of s7 plus snapshot.")
        private Path file;

        PlusDiff(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) {
            Snapshot a = Snapshot.read(file);
            Map<String, String> wanted = new LinkedHashMap<>();
            for (Snapshot.Entry v : a.values()) {
                if (v.variable() == null) {
                    throw new CliException(ExitCode.USAGE, "the snapshot has addresses: use s7 diff --live");
                }
                wanted.put(v.variable().name(), v.name());
            }
            Snapshot b = Snapshot.take(client, host(), wanted);
            return DiffCommand.show(this, a, b);
        }
    }

    /** {@code s7 plus cpu}. */
    @Command(name = "cpu", description = "Stop or start a CPU. DANGER: a stop ends the control of the process at once. Make "
            + "sure that nobody is in danger, and that you may do it.")
    static final class Cpu extends PlusTarget {

        /** What to do. */
        enum Action { STOP, START }

        @Parameters(index = "1", paramLabel = "ACTION", description = "stop or start.")
        private Action action;

        @Mixin
        private SafetyGate gate;

        Cpu(Console console) {
            super(console);
        }

        @Override
        int run(S7PlusClient client) {
            SafetyGate.Change change = new SafetyGate.Change(action == Action.STOP ? "STOP the CPU" : "START the CPU", null,
                    null, null, null);
            if (!gate.confirm(console(), target(), List.of(change))) {
                return ExitCode.SUCCESS.code();
            }
            gate.send(console(), "plus cpu", target(), change, () -> action == Action.STOP ? client.stop()
                    : client.start());
            Map<String, Object> d = document("plus-cpu");
            d.put("host", host());
            d.put("done", action.name().toLowerCase(Locale.ROOT));
            emit(new Table("DONE").row(action), d);
            return ExitCode.SUCCESS.code();
        }
    }
}
