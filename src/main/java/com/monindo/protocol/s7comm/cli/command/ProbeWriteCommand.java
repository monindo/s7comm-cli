package com.monindo.protocol.s7comm.cli.command;

import static com.monindo.protocol.s7comm.cli.command.CpuTarget.await;

import com.monindo.protocol.s7comm.BlockEntry;
import com.monindo.protocol.s7comm.BlockType;
import com.monindo.protocol.s7comm.ConnectionClosedException;
import com.monindo.protocol.s7comm.OverloadException;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Data;
import com.monindo.protocol.s7comm.S7ErrorException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7ItemException;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Stop;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.PointResult;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.DataBlock;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import com.monindo.protocol.s7comm.client.plus.SymbolName;
import com.monindo.protocol.s7comm.client.plus.SymbolResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 probe-write}: writes what the user names, checks it, and puts the value before back. */
@Command(name = ProbeWriteCommand.NAME, description = "Check the writes of one CPU, and write a report. For a test bench only: "
        + "each value that you name changes for a moment, then the command puts the value before back. Name data that moves no "
        + "equipment and that no program writes, best in a data block made for the test. The command cannot recognize a safety "
        + "program: never name its data. Without a name, it lists variables and writes nothing. Without --slot or --tsaps, it searches "
        + "the slot. The report holds the address, "
        + "the names and the values of the CPU. The command sends it to nobody.")
public final class ProbeWriteCommand extends BaseCommand {

    static final String NAME = "probe-write";
    private static final int MOST = 20;
    private static final int CANDIDATES = 50;
    /** A value that changes by itself is under the control of something else. */
    private static final int LOOKS = 5;
    private static final Duration LOOK = Duration.ofMillis(500);
    /** The shortest wait for a write without an answer. */
    private static final Duration LATE = Duration.ofSeconds(5);
    /** How often the run reads a target that it must put back. */
    private static final int TRIES = 3;
    /** The longest text of a value that goes back: the report must hold all of it. */
    private static final int MAX_BEFORE = 20_000;
    /** The language of an ordinary data block, and the one of a CPU that tells nothing. */
    private static final int ORDINARY = 5;
    private static final int NOT_TOLD = 0;

    @Parameters(index = "0", paramLabel = "HOST", description = "The CPU: its IP address, its host name, or its name in the "
            + "site profile.")
    private String host;

    @Option(names = "--address", paramLabel = "ADDRESS", description = "An address of a data block or of the markers to write "
            + "over S7comm, with its type. Can be repeated.")
    private List<String> addresses = new ArrayList<>();

    @Option(names = "--name", paramLabel = "NAME", description = "A variable to write over S7comm-plus. Can be repeated.")
    private List<String> names = new ArrayList<>();

    @Option(names = "--split-writes", description = "Also write values that need several messages. The program of the CPU then "
            + "sees a part of the new value for a moment.")
    private boolean split;

    @Option(names = "--file", paramLabel = "FILE", description = "The file of the report. Default: "
            + "probe-write-<date>-<id>.json in the working directory.")
    private Path file;

    @Mixin
    private CpuOptions options;

    @Mixin
    private ProbeSession session;

    @Mixin
    private ProbeActions actions = new ProbeActions();

    @Mixin
    private SafetyGate gate;

    final List<Map<String, Object>> rows = new ArrayList<>();
    final List<Map<String, Object>> notRestored = new ArrayList<>();
    /** Targets that hold something that the run does not know: no other write goes there. */
    private final Set<String> lost = new HashSet<>();
    /** Targets that a request of this run can have changed. */
    private final Set<String> written = new HashSet<>();
    /** Targets of a write without an answer: the CPU can still take it. No other write goes there. */
    private final Set<String> unsure = new HashSet<>();
    /** Targets that can hold the test value, because nothing proved the way back. */
    private final Set<String> open = new HashSet<>();
    /** Targets in {@link #notRestored} that hold their value now, and can change later. */
    private final Set<String> doubtful = new HashSet<>();
    private boolean audited = true;

    /** Makes the command. */
    public ProbeWriteCommand(Console console) {
        super(console);
    }

    @Override
    public Integer call() {
        if (console().via() == Console.Via.MCP) {
            throw new CliException(ExitCode.REFUSED, "refused: only a person runs probe-write. Nothing was sent.");
        }
        if (addresses.size() + names.size() > MOST) {
            throw new CliException(ExitCode.USAGE, "at most " + MOST + " addresses and names");
        }
        Target target = options.target(console(), host);
        List<S7Address> parsed = addresses.stream().map(target::address).distinct().toList();
        parsed.forEach(ProbeWriteCommand::permitted);
        List<String> variables = names.stream().map(n -> ProbeSession.variable(target, n)).distinct().toList();
        boolean nothing = parsed.isEmpty() && variables.isEmpty() && !actions.any();
        if (!nothing) {
            gate.unlocked(console(), target);
        }
        Target plus = session.target(target);
        // After Ctrl+C: the way back of each target, or a start with its waits. The time of a request counts several times.
        Duration limit = target.timeout().multipliedBy(10).plusMinutes(1);
        try (ProbeRun run = new ProbeRun(console(), NAME, target.host() + ":" + target.port(), options.reports(target.site()));
                Stop stop = new Stop(console(), limit, "stopping: putting the values before back");
                ProbeLink link = new ProbeLink(console(), run, target)) {
            run.setting("splitWrites", split);
            if (!parsed.isEmpty() || actions.any()) {
                link.openClassic(options.placed(console(), host));
            }
            if (nothing || !variables.isEmpty() || actions.any() || session.given(target)) {
                link.openPlus(plus);
            }
            link.reached();
            if (nothing) {
                return candidates(link);
            }
            identity(run, link);
            List<ProbeTarget> targets = plan(run, link, stop, parsed, variables);
            stable(run, stop, targets);
            kinds(run, link, targets);
            boolean refusal = targets.stream().anyMatch(t -> t.address() != null && t.address().area() == S7Area.DATA_BLOCK)
                    && missing(link.classic());
            return write(run, link, stop, targets, refusal);
        }
    }

    /** Outputs move the machine, and the program or the inputs replace the others at once. */
    private static void permitted(S7Address a) {
        if (a.area() != S7Area.DATA_BLOCK && a.area() != S7Area.MARKERS || a.notWritable().isPresent()) {
            throw new CliException(ExitCode.REFUSED, "refused: " + a + " is not an address of a data block or of the markers "
                    + "that can be written. Nothing was sent.");
        }
    }

    private static void identity(ProbeRun run, ProbeLink link) {
        if (link.classic() != null) {
            run.check(ProbeRun.S7, "identity", "the identity of the CPU", facts -> {
                run.identity(await(link.classic().identity()));
                return ProbeRun.pass("");
            });
        }
        if (link.plus() != null) {
            run.check(ProbeRun.PLUS, "identity", "the identity of the CPU", facts -> {
                run.identity(await(link.plus().identity()));
                return ProbeRun.pass("");
            });
        }
    }

    // ---- without a name

    private int candidates(ProbeLink link) {
        Table table = new Table("VARIABLE", "TYPE", "VALUE");
        List<Object> found = new ArrayList<>();
        if (link.plus() != null) {
            List<Symbol> all = await(link.plus().symbols()).stream().filter(s -> s.count() == 1).limit(CANDIDATES).toList();
            for (Symbol s : all) {
                SymbolResult r = await(link.plus().readAll(List.of(s.name()))).get(0);
                if (r.isSuccess() && r.programChecked() && ProbeValues.test(r.value()).isPresent()) {
                    table.row(s.name(), s.typeText(), ValueText.text(1, r.value()));
                    found.add(ProbeRun.map("name", s.name(), "type", s.typeText(), "value", ValueText.json(1, r.value())));
                }
            }
        }
        Map<String, Object> d = document(NAME);
        d.put("candidates", found);
        emit(table, d);
        if (found.isEmpty()) {
            console().note().accept("The CPU gives no list of variables that can be checked. S7comm has none: take an address "
                    + "from the project, such as DB1.DBW0:INT or DB1.DBX4.0.");
        } else {
            console().note().accept("The program of the CPU can use any of these variables.");
        }
        console().note().accept("No write was sent. Choose data that moves no equipment, then run: s7 probe-write HOST "
                + (found.isEmpty() ? "--address ADDRESS" : "--name NAME") + " --dry-run");
        return ExitCode.SUCCESS.code();
    }

    // ---- plan

    private List<ProbeTarget> plan(ProbeRun run, ProbeLink link, Stop stop, List<S7Address> parsed, List<String> variables) {
        List<ProbeTarget> targets = new ArrayList<>();
        S7Client c = link.classic();
        S7PlusClient p = link.plus();
        S7Client writer = c == null ? null : split ? link.classic(link.classicTarget(), b -> b.allowSplitWrites(true)) : c;
        S7PlusClient plusWriter = p == null ? null : split ? link.plus(link.plusTarget(), b -> b.allowSplitWrites(true)) : p;
        for (S7Address a : parsed) {
            if (c == null) {
                run.notRun(ProbeRun.S7, "write " + a, "there is no connection of S7comm");
            } else {
                before(run, stop, ProbeRun.S7, a.toString(), a.count(), () -> value(writer.readAll(List.of(a)), run, a.toString()),
                        (now, test) -> targets.add(ProbeTarget.of(link, a, writer, now, test)));
            }
        }
        for (String n : variables) {
            if (p == null) {
                run.notRun(ProbeRun.PLUS, "write " + n, "there is no session of S7comm-plus");
                continue;
            }
            Symbol[] s = new Symbol[1];
            before(run, stop, ProbeRun.PLUS, n, -1, () -> {
                s[0] = await(plusWriter.symbol(n));
                SymbolResult r = await(plusWriter.readAll(List.of(n))).get(0);
                if (r.isSuccess() && !r.programChecked()) {
                    run.notRun(ProbeRun.PLUS, "write " + n, "the CPU cannot check that its program is still the same. Name a "
                            + "direct member of a data block that is not an array");
                    return null;
                }
                return value(r, run, ProbeRun.PLUS, n);
            }, (now, test) -> targets.add(ProbeTarget.of(link, s[0], plusWriter, now, test)));
        }
        return targets;
    }

    private static S7Value value(CompletionStage<List<ReadResult>> read, ProbeRun run, String name) {
        return value(await(read).get(0), run, ProbeRun.S7, name);
    }

    /** The value of a target, or {@code null} when the way back would not give the same octets. */
    private static S7Value value(PointResult r, ProbeRun run, String protocol, String name) {
        if (!r.isSuccess()) {
            throw r.failure().orElseThrow();
        }
        if (!ProbeValues.sameForm(r.value(), r.octets().orElse(S7Data.empty()))) {
            run.notRun(protocol, "write " + name, "the CPU holds a form of this " + r.value().type() + " that a write would "
                    + "change, for example another day of the week");
            return null;
        }
        return r.value();
    }

    /** What the plan does with the present value and the test value. */
    @FunctionalInterface
    private interface Planned {
        void add(S7Value now, S7Value test);
    }

    /** Reads a target, and plans its writes unless no other value is sure. */
    private static void before(ProbeRun run, Stop stop, String protocol, String name, int count, Supplier<S7Value> read,
            Planned planned) {
        if (stop.requested()) {
            run.notRun(protocol, "write " + name, "the run was stopped");
            return;
        }
        run.check(protocol, "before " + name, "a value that can be read", facts -> {
            S7Value now = read.get();
            if (now == null) {
                return ProbeRun.pass("not written");
            }
            Object json = ValueText.json(count < 0 ? now.count() : count, now);
            facts.put("value", ProbeRun.text(json));
            S7Value test = ProbeValues.test(now).orElse(null);
            if (test == null) {
                run.notRun(protocol, "write " + name, "no other value close to the present one is sure for " + now.type());
            } else if (ProbeRun.text(json, MAX_BEFORE).length() >= MAX_BEFORE) {
                run.notRun(protocol, "write " + name, "the value is too large for the report");
            } else {
                planned.add(now, test);
            }
            return ProbeRun.pass("");
        });
    }

    /** Reads all targets several times, and removes those that something else changes. */
    private static void stable(ProbeRun run, Stop stop, List<ProbeTarget> targets) {
        if (targets.isEmpty()) {
            return;
        }
        run.check(targets.get(0).ways().get(0).protocol(), "stable-values", "each value stays the same for 2 seconds", facts -> {
            List<String> moving = new ArrayList<>();
            for (int i = 1; i < LOOKS && !stop.pause(LOOK); i++) {
                targets.removeIf(t -> {
                    String why = null;
                    try {
                        if (!reconnect(t.read()).equals(t.before())) {
                            why = "the value changes: something else controls it";
                        }
                    } catch (S7Exception e) {
                        why = "the value cannot be read again: " + ProbeRun.reason(e);
                    }
                    if (why != null) {
                        moving.add(ProbeRun.text(t.name()));
                        run.notRun(t.ways().get(0).protocol(), "write " + t.name(), why);
                    }
                    return why != null;
                });
            }
            facts.put("moving", moving);
            return ProbeRun.pass(moving.isEmpty() ? "" : moving.size() + " left out");
        });
    }

    /**
     * Leaves out each data block that the CPU does not call an ordinary one. That proves nothing about a safety program: many CPUs do
     * not tell the kind.
     */
    private static void kinds(ProbeRun run, ProbeLink link, List<ProbeTarget> targets) {
        S7Client c = link.classic();
        if (c == null || targets.stream().allMatch(t -> t.address() != null && t.address().area() != S7Area.DATA_BLOCK)) {
            return; // Only S7comm tells the kind.
        }
        run.check(ProbeRun.S7, "block-kinds", "the kind of the data blocks", facts -> {
            Map<Integer, BlockEntry> blocks = new HashMap<>();
            await(c.listBlocks(BlockType.DB)).forEach(b -> blocks.put(b.number(), b));
            List<DataBlock> named = new ArrayList<>();
            if (targets.stream().anyMatch(t -> t.symbol() != null)) {
                try {
                    named.addAll(await(link.plus().dataBlocks()));
                } catch (S7Exception e) {
                    facts.put("names", ProbeRun.reason(e)); // The check of the addresses goes on.
                }
            }
            targets.removeIf(t -> {
                BlockEntry b = blocks.get(block(t, named));
                if (b == null) {
                    return false;
                }
                facts.put("DB" + b.number(), b.languageName());
                boolean other = !ordinary(b);
                if (other) {
                    run.notRun(ProbeRun.S7, "write " + t.name(), "the CPU does not call DB" + b.number()
                            + " an ordinary data block, but " + b.languageName());
                }
                return other;
            });
            return ProbeRun.pass("");
        });
    }

    /** The number of the data block of a target, or -1. */
    static int block(ProbeTarget t, List<DataBlock> named) {
        if (t.address() != null) {
            return t.address().area() == S7Area.DATA_BLOCK ? t.address().dataBlock() : -1;
        }
        String first = SymbolName.parse(t.name()).get(0);
        return named.stream().filter(b -> SymbolName.quote(b.name()).equals(first))
                .mapToInt(DataBlock::number).findFirst().orElse(-1);
    }

    /** Whether the CPU calls a data block an ordinary one, or does not tell. */
    static boolean ordinary(BlockEntry b) {
        return b.language() == ORDINARY || b.language() == NOT_TOLD;
    }

    private static S7Address nowhere() {
        return S7Address.octets(S7Area.DATA_BLOCK, ProbeClassic.MISSING_BLOCK, 0, 1);
    }

    /** Whether the CPU says that it has no such block. Only then a write to it changes nothing. */
    private static boolean missing(S7Client c) {
        try {
            await(c.read(nowhere()));
            return false;
        } catch (S7ItemException | S7ErrorException e) {
            return true;
        } catch (S7Exception e) {
            return false;
        }
    }

    // ---- write

    private int write(ProbeRun run, ProbeLink link, Stop stop, List<ProbeTarget> targets, boolean refusal) {
        SafetyGate.Change wrong = new SafetyGate.Change("write 0 to " + nowhere() + ", a block that the CPU does not have",
                nowhere(), null, null, 0);
        List<SafetyGate.Planned> all = new ArrayList<>();
        for (ProbeTarget t : targets) {
            all.add(new SafetyGate.Planned(t.ways().get(0).target(), t.plan()));
        }
        Target one = link.classic() != null ? link.classicTarget() : link.plusTarget();
        if (refusal) {
            all.add(new SafetyGate.Planned(one, wrong));
        }
        actions.changes().forEach(c -> all.add(new SafetyGate.Planned(one, c)));
        if (!targets.isEmpty()) {
            console().note().accept("WARNING: the command cannot tell whether " + String.join(", ", targets.stream()
                    .map(t -> ProbeRun.text(t.name())).distinct().toList()) + " belong to a safety program. Stop here if you are "
                    + "not sure.");
        }
        if (all.isEmpty()) {
            console().note().accept("s7: no write is possible");
        } else if (!gate.confirm(console(), all, true)) {
            Map<String, Object> d = document(NAME);
            d.put("file", null);
            d.put("report", report(run));
            emit(run.table(), d);
            console().note().accept("No write was sent, and there is no report file.");
            return code(run);
        } else {
            actions.confirm(console(), one);
        }
        stop.hold();
        for (ProbeTarget t : targets) {
            rows.add(ProbeRun.map("target", ProbeRun.text(t.name()), "before", complete(t), "after", null));
        }
        Path out = run.file(file);
        run.complete(false);
        // Before the first write: after a kill, this file has the values to put back.
        try {
            ProbeRun.write(out, report(run));
        } catch (CliException e) {
            throw new CliException(ExitCode.INTERNAL, e.getMessage() + ". No write was sent");
        }
        for (ProbeTarget t : targets) {
            for (ProbeTarget.Way w : t.ways()) {
                String name = w.name() + " " + t.name();
                String why = stop.requested() ? "the run was stopped" : !audited ? "the audit trail cannot be written"
                        : lost.contains(t.name()) ? "the target does not hold its value before"
                        : unsure.contains(t.name()) ? "a write before had no answer, and the CPU can still take it" : null;
                if (why != null) {
                    run.notRun(w.protocol(), name, why);
                } else {
                    run.check(w.protocol(), name, "the value moves, then goes back", facts -> way(t, w, facts));
                }
            }
        }
        if (refusal && audited && !stop.requested()) {
            run.check(ProbeRun.S7, "write-missing-block", "a refusal: the CPU has no such block",
                    facts -> refused(link.classic(), link.classicTarget(), wrong));
        }
        last(targets, stop);
        actions.run(run, link, stop, gate, console(), audited && notRestored.isEmpty());
        if (!actions.audited()) {
            audited = false;
        }
        return finish(run, out);
    }

    private ProbeRun.Result refused(S7Client c, Target target, SafetyGate.Change wrong) {
        try {
            gate.send(console(), NAME, target, wrong, () -> c.write(nowhere(), S7Value.of(nowhere().type(), 0L)));
            return ProbeRun.fail("the CPU accepts a write to a block that it does not have");
        } catch (S7ItemException | S7ErrorException e) {
            return ProbeRun.pass(ProbeRun.reason(e));
        } catch (CliException e) {
            return unaudited(e);
        }
    }

    private ProbeRun.Result unaudited(CliException e) {
        console().note().accept("s7: " + e.getMessage());
        audited = false;
        return ProbeRun.fail("the audit trail cannot be written");
    }

    /** The complete value, for the report: what somebody needs to put it back by hand. */
    private static String complete(ProbeTarget t) {
        return ProbeRun.text(t.json(t.before()), MAX_BEFORE);
    }

    /** One write, the read that proves it, and the way back, which runs whatever happened before. */
    ProbeRun.Result way(ProbeTarget t, ProbeTarget.Way w, Map<String, Object> facts) {
        facts.put("before", ProbeRun.text(t.json(t.before())));
        facts.put("sent", ProbeRun.text(t.json(t.test())));
        S7Value now = reconnect(t.read());
        if (!now.equals(t.before())) {
            lost.add(t.name());
            return ProbeRun.fail("the value changed since the plan. Not written");
        }
        Long bits = t.other() == null ? null : t.other().get();
        RuntimeException refused = null;
        ProbeRun.Result audit = null;
        try {
            gate.send(console(), NAME, w.target(), t.change(t.before(), t.test()), () -> {
                written.add(t.name());
                open.add(t.name());
                return w.write().apply(t.test());
            });
        } catch (OverloadException e) {
            open.remove(t.name());
            return ProbeRun.absent(split ? "this function writes only values that fit in one message"
                    : "the value needs several messages: --split-writes permits them");
        } catch (CliException e) {
            audit = unaudited(e); // The request can be sent already: the value still goes back.
            if (open.contains(t.name())) {
                unsure.add(t.name()); // The missing line can be the one of a lost answer.
            }
        } catch (RuntimeException e) {
            refused = e;
            if (SafetyGate.unanswered(e)) {
                unsure.add(t.name());
            }
        }
        ProbeRun.Result proof = settle(t, w, refused, bits, facts);
        return audit == null || lost.contains(t.name()) ? proof : audit;
    }

    /** Reads what the CPU holds after the write, gives the verdict, and puts the value before back. */
    private ProbeRun.Result settle(ProbeTarget t, ProbeTarget.Way w, RuntimeException refused, Long bits,
            Map<String, Object> facts) {
        S7Value now;
        try {
            now = look(t);
        } catch (RuntimeException e) {
            return lose(t, "the value after the write cannot be read: " + ProbeRun.reason(e));
        }
        facts.put("after", ProbeRun.text(t.json(now)));
        ProbeRun.Result verdict;
        if (refused != null) {
            ProbeRun.Result r = ProbeRun.verdict(refused);
            verdict = now.equals(t.test()) ? new ProbeRun.Result(r.outcome(), r.detail() + ", but the CPU took the value") : r;
        } else {
            verdict = now.equals(t.test()) ? ProbeRun.pass("")
                    : ProbeRun.fail("the CPU accepts the write and holds another value");
        }
        if (bits != null) {
            verdict = neighbours(t, bits, verdict, facts);
        }
        if (now.equals(t.before())) {
            open.remove(t.name()); // Without an answer, the target stays in unsure.
            return verdict;
        }
        if (!ProbeValues.madeOf(now, t.before(), t.test())) {
            open.remove(t.name());
            return lose(t, "the CPU holds a value that the run did not write: it was left as it is");
        }
        if (now.equals(t.test())) {
            unsure.remove(t.name()); // The CPU took the write: it does not come later.
        }
        return back(t, w, now, verdict, facts);
    }

    /** The other bits of the octet must stay. */
    private static ProbeRun.Result neighbours(ProbeTarget t, long bits, ProbeRun.Result verdict, Map<String, Object> facts) {
        try {
            long after = t.other().get();
            facts.put("otherBits", after == bits ? "unchanged" : String.format("%02x, then %02x", bits, after));
            return after == bits || !verdict.outcome().equals(ProbeRun.PASS) ? verdict
                    : ProbeRun.fail("other bits of the octet changed: the write or the program of the CPU did it");
        } catch (RuntimeException e) {
            facts.put("otherBits", ProbeRun.reason(e));
            return verdict;
        }
    }

    /** Puts the value before back with a plain write, and proves it with a read. */
    private ProbeRun.Result back(ProbeTarget t, ProbeTarget.Way w, S7Value now, ProbeRun.Result verdict,
            Map<String, Object> facts) {
        ProbeTarget.Way plain = t.ways().get(0);
        try {
            if (!gate.restore(console(), NAME, plain.target(), t.change(now, t.before()),
                    () -> plain.write().apply(t.before()))) {
                audited = false;
            }
        } catch (RuntimeException e) {
            // The next read tells whether the CPU took the request.
            facts.put("restore", ProbeRun.reason(e));
        }
        try {
            S7Value end = look(t);
            facts.put("restored", ProbeRun.text(t.json(end)));
            if (end.equals(t.before())) {
                open.remove(t.name());
                return verdict;
            }
            return lose(t, "the way back of " + w.name() + " did not take effect");
        } catch (RuntimeException e) {
            return lose(t, "the value after the way back cannot be read: " + ProbeRun.reason(e));
        }
    }

    /** Reads the target. A lost answer or a lost connection does not end the way back at the first try. */
    private static S7Value look(ProbeTarget t) {
        for (int i = 1; i < TRIES; i++) {
            try {
                return t.read().get();
            } catch (S7Exception e) {
                if (!ProbeRun.isLost(e)) {
                    break;
                }
            }
        }
        return t.read().get();
    }

    /** A read, and a second one when the CPU closes the connection. */
    private static S7Value reconnect(Supplier<S7Value> read) {
        try {
            return read.get();
        } catch (ConnectionClosedException e) {
            return read.get();
        }
    }

    /**
     * Reads the targets once more, and tries the way back again where nothing proved it. A CPU can take a write after its answer was
     * given up: the run waits for it, for a limited time.
     */
    void last(List<ProbeTarget> targets, Stop stop) {
        if (!unsure.isEmpty()) {
            Duration wait = targets.get(0).ways().get(0).target().timeout().multipliedBy(2);
            stop.pause(wait.compareTo(LATE) > 0 ? wait : LATE);
        }
        // The report must come before the end of a stopped process: silent reads get a part of the time of Stop only.
        Duration most = targets.isEmpty() ? LATE : targets.get(0).ways().get(0).target().timeout().multipliedBy(4).plus(LATE);
        long start = System.nanoTime();
        for (ProbeTarget t : targets) {
            if ((open.contains(t.name()) || unsure.contains(t.name())) && System.nanoTime() - start < most.toNanos()) {
                try {
                    again(t, reconnect(t.read()));
                } catch (RuntimeException e) {
                    // The reads below tell it.
                }
            }
        }
        // Only now: the targets can share octets.
        Map<String, S7Exception> gone = new HashMap<>();
        for (int i = 0; i < targets.size(); i++) {
            ProbeTarget t = targets.get(i);
            String protocol = t.ways().get(0).protocol();
            try {
                if (gone.containsKey(protocol)) {
                    throw gone.get(protocol); // One wait for each protocol is enough.
                }
                S7Value now = reconnect(t.read());
                rows.get(i).put("after", ProbeRun.text(t.json(now)));
                if (now.equals(t.before())) {
                    forget(t); // Whatever it held before, it holds its value.
                    if (unsure.contains(t.name())) {
                        doubtful.add(ProbeRun.text(t.name()));
                        lose(t, "a write had no answer. The CPU holds the value before now, and can still take the write");
                    }
                } else if (written.contains(t.name())) {
                    lose(t, "the CPU holds another value at the end of the checks");
                }
            } catch (RuntimeException e) {
                if (e instanceof S7Exception x && ProbeRun.isLost(x)) {
                    gone.putIfAbsent(protocol, x);
                }
                if (unsure.contains(t.name()) || open.contains(t.name())) {
                    lose(t, "the value at the end of the checks cannot be read: " + ProbeRun.reason(e));
                }
            }
        }
    }

    /** Tries the way back once more, if the CPU can only hold a value of this run. */
    private void again(ProbeTarget t, S7Value now) {
        if (now.equals(t.before()) || !ProbeValues.madeOf(now, t.before(), t.test())) {
            return;
        }
        ProbeTarget.Way plain = t.ways().get(0);
        try {
            if (!gate.restore(console(), NAME, plain.target(), t.change(now, t.before()), () -> plain.write().apply(t.before()))) {
                audited = false;
            }
        } catch (RuntimeException e) {
            console().note().accept("s7: " + ProbeRun.text(t.name()) + ": " + ProbeRun.reason(e));
        }
        open.add(t.name());
        if (now.equals(t.test())) {
            unsure.remove(t.name());
        }
    }

    private void forget(ProbeTarget t) {
        String name = ProbeRun.text(t.name());
        notRestored.removeIf(n -> name.equals(n.get("target")));
    }

    private ProbeRun.Result lose(ProbeTarget t, String why) {
        lost.add(t.name());
        String name = ProbeRun.text(t.name());
        if (notRestored.stream().anyMatch(n -> name.equals(n.get("target")))) {
            return ProbeRun.fail(why); // The first reason explains more.
        }
        notRestored.add(ProbeRun.map("target", name, "before", complete(t), "reason", ProbeRun.text(why)));
        return ProbeRun.fail(why);
    }

    // ---- report

    private Map<String, Object> report(ProbeRun run) {
        return run.document("s7comm-probe-write/1", ProbeRun.map("targets", rows.stream().map(java.util.LinkedHashMap::new)
                .toList(), "notRestored", List.copyOf(notRestored), "alarms", actions.alarms()));
    }

    private int finish(ProbeRun run, Path out) {
        // What needs a person comes first, also when the report cannot be written.
        actions.alarms().forEach(console().note());
        for (Map<String, Object> n : notRestored) {
            console().note().accept((doubtful.contains(n.get("target")) ? "CHECK AGAIN: " : "NOT RESTORED: ") + n.get("target") + ", value before " + n.get("before") + ": "
                    + n.get("reason"));
        }
        if (!notRestored.isEmpty()) {
            console().note().accept("When the CPU answers again, s7 undo puts back each value that still is a test value.");
        }
        run.complete(true);
        Map<String, Object> report = report(run);
        CliException failure = null;
        try {
            ProbeRun.write(out, report);
        } catch (CliException e) {
            failure = e;
        }
        Map<String, Object> d = document(NAME);
        d.put("file", failure == null ? out.toString() : null);
        d.put("report", report);
        emit(run.table(), d);
        if (failure != null) {
            console().note().accept("s7: " + failure.getMessage());
            return (notRestored.isEmpty() && actions.alarms().isEmpty() ? ExitCode.INTERNAL : ExitCode.PARTIAL).code();
        }
        run.end(out);
        return code(run);
    }

    /** A value that is not back is worse than an audit trail that misses a line. */
    private int code(ProbeRun run) {
        if (notRestored.isEmpty() && actions.alarms().isEmpty() && !audited) {
            return ExitCode.INTERNAL.code();
        }
        return (!notRestored.isEmpty() || !actions.alarms().isEmpty() || run.has(ProbeRun.FAIL) || run.has(ProbeRun.NO_ANSWER) ? ExitCode.PARTIAL
                : ExitCode.SUCCESS).code();
    }
}
