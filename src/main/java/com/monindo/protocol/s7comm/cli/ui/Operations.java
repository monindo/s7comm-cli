package com.monindo.protocol.s7comm.cli.ui;

import static com.monindo.protocol.s7comm.cli.args.Arguments.duration;
import static com.monindo.protocol.s7comm.cli.args.Arguments.option;
import static com.monindo.protocol.s7comm.cli.args.Arguments.text;
import static com.monindo.protocol.s7comm.cli.args.Arguments.texts;

import com.monindo.protocol.s7comm.cli.args.Arguments;
import com.monindo.protocol.s7comm.cli.args.Arguments.Arg;
import com.monindo.protocol.s7comm.cli.args.Arguments.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The operations of the page of {@code s7 ui}: a fixed table. Each one runs one command of the CLI. The table is not the one of
 * {@code s7 mcp}: an operation here gives nothing to an agent. The class is immutable.
 */
final class Operations {

    /** The most values of one read. */
    static final int MAX_VALUES = 100;
    /** The arguments that name a file of the session: the page gives its identifier, never a path. */
    static final Set<String> FILES = Set.of("snapshot", "other", "plan", "from");
    /** The argument that names a configuration of the start of the page by its number. */
    static final String CONFIG = "config";
    /** The argument with the name of a site profile. A path is refused. */
    static final String PROFILE = "profile";
    /** The argument that uses the certificate authority of the start of the page. */
    static final String AUTHORITY = "authority";
    /** The argument with the SHA-256 of a certificate. */
    static final String CERTIFICATE = "certificate";

    /** How an operation runs. */
    enum Mode {
        /** It only reads: every change is refused. A question about a certificate waits for the answer of the person. */
        READ,
        /** It makes a plan. Another request sends this plan only. */
        PLAN,
        /** It asks during its run, and waits for the answer of the person. */
        ASK,
        /** It serves until somebody stops it. */
        SERVE
    }

    /** What the command writes. */
    enum Format {
        /** One JSON document. */
        JSON,
        /** One JSON document on each line. */
        LINES,
        /** A text. */
        TEXT,
        /** One JSON document, from a command without the option {@code --output}. */
        DOCUMENT
    }

    /**
     * A file that the command writes, for a download.
     *
     * @param option the option, or empty for a parameter at the end
     * @param name   the name of the file, or empty for a directory
     * @param only   the flag of the request that asks for it, or empty for always
     * @param kept   whether it stays on this computer after the end of the page
     */
    record Output(String option, String name, String only, boolean kept) {
    }

    /**
     * An operation.
     *
     * @param name    the name in a request
     * @param command the words of the command
     * @param fixed   options that each run has
     * @param mode    how it runs
     * @param format  what it writes
     * @param args    the arguments
     * @param outputs the files that it writes
     */
    record Operation(String name, List<String> command, List<String> fixed, Mode mode, Format format, List<Arg> args,
            List<Output> outputs) {

        /** Copies the lists. */
        Operation {
            command = List.copyOf(command);
            fixed = List.copyOf(fixed);
            args = List.copyOf(args);
            outputs = List.copyOf(outputs);
        }

        /** Whether the command can reach a CPU. A simulated CPU is of this computer. */
        boolean reaches() {
            return knows("timeout") || name.equals("undo");
        }

        /** Whether it reads until somebody stops it, so that a stop loses nothing. */
        boolean live() {
            return command.contains("watch");
        }

        /** Whether the command may change something. */
        boolean change() {
            return mode != Mode.READ;
        }

        boolean knows(String argument) {
            return args.stream().anyMatch(a -> a.name().equals(argument));
        }

        private Operation with(Output... files) {
            return new Operation(name, command, fixed, mode, format, args, List.of(files));
        }

        private Operation as(String other, String... options) {
            return new Operation(other, command, List.of(options), mode, format, args, outputs);
        }
    }

    private static final List<Arg> CPU = List.of(text("cpu", true, ""));
    private static final Arg ADDRESSES = texts("addresses", true, "", MAX_VALUES);
    private static final Arg NAMES = texts("names", true, "", MAX_VALUES);
    private static final Arg VALUES = texts("values", true, "", MAX_VALUES);
    private static final Arg UNCHECKED = flag("uncheckedProgram", "--unchecked-program");
    private static final Arg LENGTH = duration("duration", "--for", "");
    private static final Arg INTERVAL = duration("interval", "--interval", "");
    private static final Arg COUNT = option("count", Kind.INTEGER, "--count", "", 1, 1_000_000);
    private static final List<Arg> TIME = List.of(duration("timeout", "--timeout", ""));
    private static final List<Arg> ROUTE = List.of(option("port", Kind.INTEGER, "--port", "", 1, 65_535),
            option("rack", Kind.INTEGER, "--rack", "", 0, 7), option("slot", Kind.INTEGER, "--slot", "", 0, 31),
            word("type", "--type"), word("tsaps", "--tsaps"), flag("anomalyReports", "--anomaly-reports"));
    private static final List<Arg> SESSION = List.of(word(CERTIFICATE, "--certificate"), word("user", "--user"),
            word("weakestSecurity", "--weakest-security"), word("publicKey", "--public-key"));
    private static final List<Arg> SKILLS = List.of(texts("skills", false, "", 20), word("agent", "--agent"),
            word("scope", "--scope"), flag("force", "--force"));

    /** The operations. */
    static final List<Operation> ALL = List.of(
            plain("site", Mode.READ, text(PROFILE, false, ""), flag("list", "--list")),
            sites("add", text(PROFILE, true, ""), flag("replace", "--replace")),
            sites("set", text(PROFILE, true, ""), flag("noReports", "--no-anomaly-reports"),
                    many("removeCpus", false, "", 256, "--remove-cpu")),
            of("site-use", List.of("site", "use"), Mode.ASK, List.of(text(PROFILE, false, ""), flag("none", "--none"))),
            of("site-remove", List.of("site", "remove"), Mode.ASK, List.of(text(PROFILE, true, ""))),
            plain("version", Mode.READ), new Operation("describe", List.of("describe"), List.of(), Mode.READ, Format.DOCUMENT, List.of(), List.of()),
            new Operation("completion", List.of("completion"), List.of(), Mode.READ, Format.TEXT, List.of(), List.of()),
            cpus("doctor", Mode.READ), cpus("survey", Mode.READ, texts("cpus", false, "", 256))
                    .with(new Output("--snapshots", "", "snapshots", false)),
            classic("info", Mode.READ), classic("read", Mode.READ, ADDRESSES),
            classic("blocks", Mode.READ, word("blockType", "--block-type")),
            classic("slots", Mode.READ, option("maxSlot", Kind.INTEGER, "--max-slot", "", 0, 31)),
            lines(classic("watch", Mode.READ, ADDRESSES, INTERVAL, LENGTH, COUNT, flag("subscribe", "--subscribe"))),
            classic("upload", Mode.READ, text("block", true, "")).with(new Output("", "block.bin", "", false)),
            classic("snapshot", Mode.READ, texts("addresses", false, "", MAX_VALUES), flag("dataBlocks", "--data-blocks"))
                    .with(new Output("--file", "snapshot.json", "", false)),
            cpus("diff", Mode.READ, text("snapshot", true, ""), text("other", true, "")),
            cpus("diff", Mode.READ, text("snapshot", true, ""), text("cpu", true, "")).as("diff-live", "--live"),
            classic("write", Mode.PLAN, text("address", true, ""), VALUES),
            classic("clock", Mode.READ), classic("clock", Mode.ASK, word("set", "--set")).as("clock-set"),
            classic("cpu", Mode.ASK, text("action", true, "")),
            plain("audit", Mode.READ, option("count", Kind.INTEGER, "--count", "", 1, 10_000)),
            plain("undo", Mode.ASK, word("session", "--session"), UNCHECKED),
            cpus("checkout", Mode.ASK, text("plan", true, ""), UNCHECKED).with(new Output("--report", "checkout.md", "", false),
                    new Output("--junit", "checkout.xml", "", false)),
            probe("probe", Mode.READ, flag("noSubscribe", "--no-subscribe"), flag("classicPassword", "--classic-password"))
                    .with(new Output("--file", "probe.json", "", false)),
            probe("probe-write", Mode.ASK, flag("splitWrites", "--split-writes"), flag("setClock", "--set-clock"),
                    flag("stop", "--stop"), flag("warmRestart", "--warm-restart"), flag("coldRestart", "--cold-restart"))
                    .with(new Output("--file", "probe-write.json", "", true)),
            named("info", Mode.READ), named("certificate", Mode.READ), named("browse", Mode.READ, text("name", false, "")),
            named("symbols", Mode.READ, text("block", false, ""), flag("blocks", "--blocks")), named("read", Mode.READ, NAMES),
            lines(named("watch", Mode.READ, NAMES, INTERVAL, LENGTH, COUNT)),
            named("snapshot", Mode.READ, texts("names", false, "", MAX_VALUES), flag("all", "--all"))
                    .with(new Output("--file", "snapshot.json", "", false)),
            named("diff", Mode.READ, text("snapshot", true, "")),
            named("write", Mode.PLAN, text("name", true, ""), VALUES, UNCHECKED), named("cpu", Mode.ASK, text("action", true, "")),
            server("sim", List.of("sim"), many("blocks", false, "", 100, "--db"), many("values", false, "", 1_000, "--set"),
                    word("from", "--from"), flag("allowWrites", "--allow-writes"), flag("allowControl", "--allow-control")),
            server("plus-sim", List.of("plus", "sim"), many("variables", false, "", 1_000, "--var"), word("from", "--from"),
                    flag("allowWrites", "--allow-writes"), flag("allowControl", "--allow-control"),
                    word("weakestSecurity", "--weakest-security"), flag("noTls", "--no-tls")),
            new Operation("serve", List.of("serve"), List.of(), Mode.SERVE, Format.LINES, List.of(text(CONFIG, true, ""), LENGTH,
                    flag("watchConfig", "--watch-config"), word("metrics", "--metrics"),
                    many("metricsAllowFrom", false, "", 32, "--metrics-allow-from")),
                    List.of(new Output("--audit-file", "serve.jsonl", "", true))),
            new Operation("serve-check", List.of("serve"), List.of("--check"), Mode.READ, Format.JSON,
                    List.of(text(CONFIG, true, "")), List.of()),
            new Operation("skills-list", List.of("skills", "list"), List.of(), Mode.READ, Format.JSON, List.of(), List.of()),
            new Operation("skills-show", List.of("skills", "show"), List.of(), Mode.READ, Format.TEXT,
                    List.of(text("skill", true, ""), text("file", false, "")), List.of()),
            skills("install"), skills("update"), skills("remove"));

    private Operations() {
    }

    private static Arg flag(String name, String option) {
        return option(name, Kind.FLAG, option, "", 0, 0);
    }

    private static Arg word(String name, String option) {
        return option(name, Kind.TEXT, option, "", 1, Arguments.MAX_TEXT);
    }

    private static Arg many(String name, boolean required, String description, int most, String option) {
        return new Arg(name, Kind.TEXTS, required, description, Optional.of(option), 1, most);
    }

    @SafeVarargs
    private static Operation of(String name, List<String> command, Mode mode, List<Arg>... args) {
        List<Arg> all = new ArrayList<>();
        for (List<Arg> a : args) {
            all.addAll(a);
        }
        return new Operation(name, command, List.of(), mode, Format.JSON, all, List.of());
    }

    private static Operation plain(String command, Mode mode, Arg... args) {
        return of(command, List.of(command), mode, List.of(args));
    }

    /** A command for several CPUs, over S7comm. */
    private static Operation cpus(String command, Mode mode, Arg... args) {
        return of(command, List.of(command), mode, List.of(args), ROUTE, TIME);
    }

    private static Operation classic(String command, Mode mode, Arg... args) {
        return of(command, List.of(command), mode, CPU, List.of(args), ROUTE, TIME);
    }

    private static Operation named(String command, Mode mode, Arg... args) {
        return of("plus-" + command, List.of("plus", command), mode, CPU, List.of(args), TIME, SESSION,
                List.of(option("port", Kind.INTEGER, "--port", "", 1, 65_535), word(AUTHORITY, "--ca")));
    }

    private static Operation probe(String command, Mode mode, Arg... args) {
        return of(command, List.of(command), mode, CPU, List.of(many("addresses", false, "", 50, "--address"),
                many("names", false, "", 50, "--name")), List.of(args), ROUTE, TIME, SESSION);
    }

    private static Operation server(String name, List<String> command, Arg... args) {
        return of(name, command, Mode.SERVE, List.of(word("bind", "--bind"), option("port", Kind.INTEGER, "--port", "", 0, 65_535),
                LENGTH), List.of(args));
    }

    /** A change of a site profile. The arguments have names of their own: these are settings of the file, not of the task. */
    private static Operation sites(String action, Arg... args) {
        return of("site-" + action, List.of("site", action), Mode.ASK, List.of(args), List.of(word("description", "--description"),
                duration("siteTimeout", "--timeout", ""), flag("reports", "--anomaly-reports"), flag("lock", "--read-only"),
                many("cpuLines", false, "", 256, "--cpu")));
    }

    private static Operation skills(String action) {
        return of("skills-" + action, List.of("skills", action), Mode.ASK, SKILLS);
    }

    private static Operation lines(Operation o) {
        return new Operation(o.name(), o.command(), o.fixed(), o.mode(), Format.LINES, o.args(), o.outputs());
    }

    /** Finds an operation by the name of a request. */
    static Optional<Operation> find(Object name) {
        return ALL.stream().filter(o -> o.name().equals(name)).findFirst();
    }
}
