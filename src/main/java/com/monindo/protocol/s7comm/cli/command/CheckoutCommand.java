package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Stop;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 checkout}: a list of reads and writes with their expected values, for a commissioning. */
@Command(name = "checkout", description = "Run a plan of checks: read values, write test values, compare, and write the values "
        + "before back. It asks once for all writes of the plan.")
public final class CheckoutCommand extends BaseCommand {

    private static final Duration POLL = Duration.ofMillis(100);
    private static final String STOPPED = "the run was stopped";

    @Parameters(index = "0", paramLabel = "PLAN", description = "The JSON file of the plan.")
    private Path file;

    @Mixin
    private CpuOptions options;

    @Mixin
    private SafetyGate gate;

    @Mixin
    private ProgramCheck program;

    @Option(names = "--report", paramLabel = "FILE", description = "A new Markdown file for the result.")
    private Path report;

    @Option(names = "--junit", paramLabel = "FILE", description = "A new JUnit XML file for the result.")
    private Path junit;

    /** Makes the command. */
    public CheckoutCommand(Console console) {
        super(console);
    }

    /** The result of one step. An error is a step that did not come to its comparison. */
    record Outcome(String step, boolean passed, boolean error, String detail, double seconds, Map<String, Object> notBack) {

        Outcome(String step, boolean passed, boolean error, String detail, double seconds) {
            this(step, passed, error, detail, seconds, null);
        }
    }

    /** A step with its values in the CPU. The {@code failure} says why there are none. */
    private record Ready(CheckoutPlan.Step step, Point write, S7Value value, S7Value before, Point read, S7Value equal,
            String failure) {
    }

    private static Ready prepare(Connections all, CheckoutPlan.Step s) {
        try {
            Point write = null;
            S7Value value = null;
            S7Value before = null;
            if (s.write().isPresent()) {
                write = Point.of(all, s.cpu(), s.write().get(), s.byName());
                value = write.parse(s.value());
                before = write.read();
            }
            Point read = s.read().isPresent() ? Point.of(all, s.cpu(), s.read().get(), s.byName()) : write;
            return new Ready(s, write, value, before, read, s.equals().isPresent() ? read.parse(s.equals().get()) : null, null);
        } catch (S7Exception e) {
            return new Ready(s, null, null, null, null, null, Text.oneLine(e.getMessage()));
        }
    }

    private static boolean matches(Ready r, S7Value value) {
        if (r.equal() != null) {
            return value.equals(r.equal());
        }
        for (Object o : ValueText.json(r.read().count(), value) instanceof List<?> l ? l
                : List.of(ValueText.json(r.read().count(), value))) {
            // A NaN is not in any range.
            if (!(o instanceof Number n) || !(n.doubleValue() >= r.step().min().orElse(Double.NEGATIVE_INFINITY)
                    && n.doubleValue() <= r.step().max().orElse(Double.POSITIVE_INFINITY))) {
                return false;
            }
        }
        return true;
    }

    private static Outcome compare(Ready r, long start, Stop stop) {
        long end = System.nanoTime() + r.step().within().toNanos();
        while (true) {
            S7Value value = r.read().read();
            boolean ok = matches(r, value);
            if (ok || System.nanoTime() - end >= 0) {
                return new Outcome(r.step().name(), ok, false, Text.oneLine(r.read().label() + " is "
                        + ValueText.text(r.read().count(), value)), seconds(start));
            }
            if (stop.pause(POLL)) {
                return new Outcome(r.step().name(), false, true, STOPPED, seconds(start));
            }
        }
    }

    private static double seconds(long start) {
        return (System.nanoTime() - start) / 1e9;
    }

    private void send(Point p, S7Value before, S7Value value) {
        gate.send(console(), "checkout", p.target(), p.change(before, value), () -> p.write(value));
    }

    private Outcome run(Ready r, Stop stop) {
        long start = System.nanoTime();
        String name = r.step().name();
        if (stop.requested()) {
            return new Outcome(name, false, true, "not run: " + STOPPED, 0);
        }
        if (r.failure() != null) {
            return new Outcome(name, false, true, r.failure(), 0);
        }
        if (r.write() == null) {
            return attempt(r, start, stop);
        }
        S7Value before;
        Outcome result;
        try {
            before = r.write().read(); // An earlier step can have changed it.
        } catch (S7Exception e) {
            return new Outcome(name, false, true, Text.oneLine(e.getMessage()), seconds(start));
        }
        try {
            send(r.write(), before, r.value());
            result = r.step().conditional() ? attempt(r, start, stop) : new Outcome(name, true, false, "written "
                    + ValueText.text(r.write().count(), r.value()), seconds(start));
        } catch (S7Exception e) {
            result = new Outcome(name, false, true, Text.oneLine(e.getMessage()), seconds(start));
        }
        return r.step().restore() ? restore(r, before, result, start) : result;
    }

    private static Outcome attempt(Ready r, long start, Stop stop) {
        try {
            return compare(r, start, stop);
        } catch (S7Exception e) {
            return new Outcome(r.step().name(), false, true, Text.oneLine(e.getMessage()), seconds(start));
        }
    }

    /** Also after a write that failed: without an answer, nobody knows whether the CPU has the new value. */
    private Outcome restore(Ready r, S7Value before, Outcome result, long start) {
        try {
            S7Value now = r.write().read();
            if (!now.equals(before)) {
                send(r.write(), now, before);
            }
            return result;
        } catch (S7Exception e) {
            return new Outcome(result.step(), false, true, "THE VALUE BEFORE IS NOT BACK in " + Text.oneLine(
                    r.write().label()) + ", it was " + ValueText.text(r.write().count(), before) + ": "
                    + Text.oneLine(e.getMessage()) + "; " + result.detail(), seconds(start), Map.of("cpu",
                    Text.oneLine(r.write().target().name()), "target", Text.oneLine(r.write().label()), "before",
                    ValueText.text(r.write().count(), before), "reason", Text.oneLine(e.getMessage())));
        }
    }

    @Override
    public Integer call() {
        CheckoutPlan plan = CheckoutPlan.load(file);
        SnapshotCommand.absent(report);
        SnapshotCommand.absent(junit);
        Instant started = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        List<Outcome> outcomes = new ArrayList<>();
        // After Ctrl+C, the step that runs puts the value before back, and no other step starts.
        try (Connections all = new Connections(console(), options, program.unchecked());
                Stop stop = new Stop(console(), Duration.ofMinutes(1), "stopping: putting the value before back")) {
            List<Ready> steps = plan.steps().stream().map(s -> prepare(all, s)).toList();
            List<SafetyGate.Planned> writes = steps.stream().filter(r -> r.write() != null)
                    .map(r -> new SafetyGate.Planned(r.write().target(), r.write().change(r.before(), r.value()))).toList();
            if (!writes.isEmpty() && !gate.confirm(console(), writes)) {
                return ExitCode.SUCCESS.code();
            }
            stop.hold();
            steps.forEach(r -> outcomes.add(run(r, stop)));
        }
        int failed = (int) outcomes.stream().filter(o -> !o.passed()).count();
        Table table = new Table("STEP", "RESULT", "DETAIL");
        List<Object> list = new ArrayList<>();
        for (Outcome o : outcomes) {
            table.row(o.step(), word(o), o.detail());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("step", o.step());
            m.put("result", word(o));
            m.put("detail", o.detail());
            m.put("seconds", Math.round(o.seconds() * 1000) / 1000.0);
            if (o.notBack() != null) {
                m.put("notBack", o.notBack());
            }
            list.add(m);
        }
        Map<String, Object> d = document("checkout");
        d.put("title", plan.title());
        d.put("time", started.toString());
        d.put("session", console().session());
        d.put("passed", outcomes.size() - failed);
        d.put("failed", failed);
        d.put("steps", list);
        emit(table, d);
        write(report, markdown(plan.title(), started, outcomes, failed));
        write(junit, JunitReport.of(plan.title(), started, outcomes));
        return (failed == 0 ? ExitCode.SUCCESS : ExitCode.PARTIAL).code();
    }

    private static String word(Outcome o) {
        return o.passed() ? "pass" : o.error() ? "error" : "fail";
    }

    private static String cell(String text) {
        return Text.escape(text).replace("\\", "\\\\").replace("|", "\\|").replace("<", "&lt;");
    }

    private static String markdown(String title, Instant started, List<Outcome> outcomes, int failed) {
        StringBuilder sb = new StringBuilder("# ").append(cell(title)).append("\n\n").append(started).append(": ")
                .append(outcomes.size() - failed).append(" passed, ").append(failed)
                .append(" not passed.\n\n| Step | Result | Detail |\n|---|---|---|\n");
        outcomes.forEach(o -> sb.append("| ").append(cell(o.step())).append(" | ").append(word(o)).append(" | ")
                .append(cell(o.detail())).append(" |\n"));
        return sb.toString();
    }

    private static void write(Path target, String text) {
        if (target != null) {
            try {
                SecureFiles.write(target, text);
            } catch (IOException e) {
                throw new CliException(ExitCode.INTERNAL, "cannot write " + target + ": " + SecureFiles.reason(e));
            }
        }
    }
}
