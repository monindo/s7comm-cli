package com.monindo.protocol.s7comm.cli.command;

import static com.monindo.protocol.s7comm.cli.command.CpuTarget.await;

import com.monindo.protocol.s7comm.CpuState;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Question;
import com.monindo.protocol.s7comm.cli.Stop;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import java.time.Duration;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Supplier;
import picocli.CommandLine.Option;

/** The checks of {@code probe-write} that disturb the CPU. Each one has its own option and its own confirmation. */
final class ProbeActions {

    /** How far the clock can be from the one that was set, with the time of the requests. */
    private static final Duration CLOCK = Duration.ofSeconds(3);
    /** How long a CPU can take to stop or to start. */
    private static final Duration LONGEST = Duration.ofMinutes(1);
    /** The same after Ctrl+C: the start and the alarm must come before the end of the process. */
    private static final Duration HURRY = Duration.ofSeconds(20);
    /** How long a CPU can take a stop after its answer was given up. */
    private static final Duration LATE = Duration.ofSeconds(10);
    private static final String LOOK = "look at its state again with s7 info or s7 plus info. If it is in STOP, start it with s7 cpu, "
            + "s7 plus cpu or its switch.";

    @Option(names = "--set-clock", description = "Set the clock of the CPU to the time that it has, and read it again.")
    private boolean clock;

    @Option(names = "--stop", description = "Stop the program of the CPU, then start it again. This halts the machine.")
    private boolean halt;

    @Option(names = "--warm-restart", description = "Restart the program of the CPU over S7comm, with the retentive data. The "
            + "machine can start.")
    private boolean warm;

    @Option(names = "--cold-restart", description = "Restart the program of the CPU over S7comm, with the initial data. This "
            + "deletes the retentive data, and the command cannot put it back.")
    private boolean cold;

    @Option(names = "--confirm-set-clock", description = "Confirm --set-clock without a question. --yes is not enough.")
    private boolean clockSure;

    @Option(names = "--confirm-stop", description = "Confirm --stop without a question. --yes is not enough.")
    private boolean haltSure;

    @Option(names = "--confirm-warm-restart", description = "Confirm --warm-restart without a question. --yes is not enough.")
    private boolean warmSure;

    @Option(names = "--confirm-cold-restart", description = "Confirm --cold-restart without a question. --yes is not enough.")
    private boolean coldSure;

    private final List<String> alarms = new ArrayList<>();
    private boolean audited = true;

    private record Action(String option, String text, boolean sure) {
    }

    private List<Action> chosen() {
        List<Action> all = new ArrayList<>();
        if (clock) {
            all.add(new Action("--set-clock", "set the clock to the time that the CPU has", clockSure));
        }
        if (halt) {
            all.add(new Action("--stop", "stop the program of the CPU, which halts the machine, then start it again", haltSure));
        }
        if (warm) {
            all.add(new Action("--warm-restart", "restart the program of the CPU: the machine can start", warmSure));
        }
        if (cold) {
            all.add(new Action("--cold-restart", "restart the program of the CPU and delete its retentive data, which the "
                    + "command cannot put back", coldSure));
        }
        return all;
    }

    boolean any() {
        return !chosen().isEmpty();
    }

    List<SafetyGate.Change> changes() {
        return chosen().stream().map(a -> change(a.text())).toList();
    }

    private static SafetyGate.Change change(String text) {
        return new SafetyGate.Change(text, null, null, null, null);
    }

    /** One more question for each action, before anything is sent. */
    void confirm(Console console, Target target) {
        for (Action a : chosen()) {
            if (!a.sure() && !console.confirm().ask(new Question(Question.Kind.ACTION, a.option() + " on "
                    + ProbeRun.text(target.name()) + ": " + a.text() + ". Are you sure that nothing can be damaged?",
                    List.of(new Question.Item(ProbeRun.text(target.name()), a.text(), null, null, null)), null)).orElse(false)) {
                throw new CliException(ExitCode.REFUSED, "refused: " + a.option() + " is not confirmed. Without a terminal, "
                        + "give --confirm" + a.option().substring(1) + ". Nothing was sent.");
            }
        }
    }

    /** What the user must read first at the end: a CPU that did not start again. */
    List<String> alarms() {
        return List.copyOf(alarms);
    }

    /** Whether the audit trail has every line. */
    boolean audited() {
        return audited;
    }

    void run(ProbeRun run, ProbeLink link, Stop stop, SafetyGate gate, Console console, boolean restored) {
        if (!any()) {
            return;
        }
        if (!restored) {
            run.notRun(ProbeRun.S7, "clock, stop and restarts", "a value was not put back, or the audit trail is not complete");
            return;
        }
        S7Client c = link.classic();
        S7PlusClient p = link.plus();
        if (c != null) {
            Steps s = new Steps(run, stop, gate, console, ProbeRun.S7, link.classicTarget(), () -> await(c.cpuState()));
            if (clock) {
                clock(s, () -> await(c.readClock()), t -> c.setClock((java.time.LocalDateTime) t));
            }
            if (halt) {
                stopAndStart(s, c::stop, c::warmRestart);
            }
            if (warm) {
                restart(s, "warm-restart", c::warmRestart);
            }
            if (cold) {
                restart(s, "cold-restart", c::coldRestart);
            }
        } else if (warm || cold) {
            run.notRun(ProbeRun.S7, "warm and cold restart", "they need a connection of S7comm");
        }
        if (p != null) {
            Steps s = new Steps(run, stop, gate, console, ProbeRun.PLUS, link.plusTarget(), () -> await(p.cpuState()));
            if (clock) {
                clock(s, () -> await(p.readClock()), t -> p.setClock((java.time.Instant) t));
            }
            if (halt) {
                stopAndStart(s, p::stop, p::start);
            }
        }
    }

    /** What the actions of one protocol need. */
    private record Steps(ProbeRun run, Stop stop, SafetyGate gate, Console console, String protocol, Target target,
            Supplier<CpuState> state) {

        boolean stopped(String name) {
            if (stop.requested()) {
                run.notRun(protocol, name, "the run was stopped");
            }
            return stop.requested();
        }

        CpuState look() {
            try {
                return state.get();
            } catch (RuntimeException e) {
                return CpuState.UNKNOWN; // Also after an unexpected failure: the start and the alarm must follow.
            }
        }

        /** Whether the CPU shows another state than RUN in this time. No answer proves nothing. */
        boolean leaves(Duration longest) {
            long start = System.nanoTime();
            CpuState now = look();
            while ((now == CpuState.RUN || now == CpuState.UNKNOWN) && System.nanoTime() - start < longest.toNanos()
                    && !stop.pause(Duration.ofMillis(300))) {
                now = look();
            }
            return now != CpuState.RUN && now != CpuState.UNKNOWN;
        }

        /** Waits until the CPU has a state, for a limited time. A CPU that restarts can close the connection. */
        CpuState until(CpuState wanted, Duration longest) {
            long start = System.nanoTime();
            CpuState now = look();
            while (now != wanted && System.nanoTime() - start < (stop.requested() && longest.compareTo(HURRY) > 0 ? HURRY
                    : longest).toNanos()) {
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return now;
                }
                now = look();
            }
            return now;
        }
    }

    /** One request with its audit lines. The answer of a CPU that restarts can be lost: the state tells more. */
    private RuntimeException send(Steps s, String text, Supplier<CompletionStage<Void>> request) {
        try {
            s.gate().send(s.console(), ProbeWriteCommand.NAME, s.target(), change(text), request);
            return null;
        } catch (CliException e) {
            throw e;
        } catch (RuntimeException e) {
            return e;
        }
    }

    private void clock(Steps s, Supplier<? extends Temporal> read, Function<Temporal, CompletionStage<Void>> set) {
        if (left(s, "set-clock")) {
            return;
        }
        s.run().check(s.protocol(), "set-clock", "the clock takes the time", facts -> {
            Temporal before = read.get();
            long at = System.nanoTime();
            facts.put("before", before.toString());
            RuntimeException refused = guarded(s, facts, () -> send(s, "set the clock to the time that the CPU has",
                    () -> set.apply(before.plus(Duration.ofNanos(System.nanoTime() - at)))));
            if (refused != null) {
                return ProbeRun.verdict(refused);
            }
            Temporal after = read.get();
            facts.put("after", after.toString());
            Duration drift = Duration.between(before.plus(Duration.ofNanos(System.nanoTime() - at)), after).abs();
            return drift.compareTo(CLOCK) <= 0 ? ProbeRun.pass("") : ProbeRun.fail("the clock is " + drift + " away");
        });
    }

    /** A request whose audit trail can fail: then no other action runs. */
    private RuntimeException guarded(Steps s, Map<String, Object> facts, Supplier<RuntimeException> send) {
        try {
            return send.get();
        } catch (CliException e) {
            audited = false;
            facts.put("audit", ProbeRun.reason(e));
            s.console().note().accept("s7: " + ProbeRun.reason(e));
            throw new IllegalStateException("the audit trail cannot be written", e);
        }
    }

    /** Whether an action does not run. After an alarm, a person looks at the CPU first. */
    private boolean left(Steps s, String name) {
        String why = !audited ? "the audit trail is not complete"
                : !alarms.isEmpty() ? "the state of the CPU is not sure after the check before" : null;
        if (why != null) {
            s.run().notRun(s.protocol(), name, why);
        }
        return why != null || s.stopped(name);
    }

    /**
     * What became of a request that changes the state of the CPU.
     *
     * @param sent    whether it can have left the computer
     * @param doubt   whether nobody knows if the CPU did it: it can still do it later
     * @param refused the failure, or {@code null}
     */
    private record Sent(boolean sent, boolean doubt, RuntimeException refused) {

        /** Whether the CPU does it, or can do it. */
        boolean possible() {
            return sent && (doubt || refused == null);
        }

        ProbeRun.Result failure() {
            return refused != null ? ProbeRun.verdict(refused) : ProbeRun.fail("the audit trail cannot be written");
        }
    }

    private Sent request(Steps s, Map<String, Object> facts, String text, Supplier<CompletionStage<Void>> request) {
        boolean[] sent = new boolean[1];
        try {
            RuntimeException refused = guarded(s, facts, () -> send(s, text, () -> {
                sent[0] = true;
                return request.get();
            }));
            return new Sent(sent[0], refused != null && SafetyGate.unanswered(refused), refused);
        } catch (IllegalStateException e) {
            return new Sent(sent[0], sent[0], null); // The missing line can be the one of a lost answer.
        }
    }

    private void stopAndStart(Steps s, Supplier<CompletionStage<Void>> halting, Supplier<CompletionStage<Void>> starting) {
        if (left(s, "stop")) {
            return;
        }
        s.run().check(s.protocol(), "stop", "the CPU stops, then runs again", facts -> {
            CpuState before = s.look();
            facts.put("before", before.toString());
            if (before != CpuState.RUN) {
                return ProbeRun.absent("the CPU is not in RUN: the run leaves it as it is");
            }
            Sent stop = request(s, facts, "stop the program of the CPU", halting);
            if (!stop.possible()) {
                return stop.failure();
            }
            CpuState now = s.until(CpuState.STOP, stop.doubt() ? LATE : LONGEST);
            facts.put("after", now.toString());
            ProbeRun.Result result = stop.doubt() ? stop.failure() : now == CpuState.STOP ? ProbeRun.pass("")
                    : ProbeRun.fail("the CPU accepts the stop and is in " + now);
            if (now != CpuState.STOP) {
                alarms.add((stop.doubt() ? "THE STOP HAD NO ANSWER" : "THE CPU ACCEPTED THE STOP") + ", and nothing shows that the CPU "
                        + "stopped. It can stop later: " + LOOK);
            }
            if (now == CpuState.RUN) {
                return result;
            }
            try {
                if (!s.gate().restore(s.console(), ProbeWriteCommand.NAME, s.target(), change("start the program of the CPU"),
                        starting)) {
                    audited = false;
                }
            } catch (RuntimeException e) {
                facts.put("start", ProbeRun.reason(e));
            }
            CpuState end = s.until(CpuState.RUN, LONGEST);
            facts.put("end", end.toString());
            if (end != CpuState.RUN) {
                alarms.add("THE CPU DID NOT START AGAIN: its state is " + end + ". Start it with s7 cpu, s7 plus cpu or its switch.");
                return ProbeRun.fail("the CPU did not start again: " + end);
            }
            return result;
        });
    }

    private void restart(Steps s, String name, Supplier<CompletionStage<Void>> request) {
        if (left(s, name)) {
            return;
        }
        s.run().check(s.protocol(), name, "the CPU runs after the restart", facts -> {
            CpuState before = s.look();
            facts.put("before", before.toString());
            String text = name.replace('-', ' ');
            Sent restart = request(s, facts, text + " of the CPU", request);
            if (!restart.possible()) {
                return restart.failure();
            }
            // Without an answer, only another state proves that the CPU does it now and not later.
            boolean seen = !restart.doubt() || s.leaves(LATE);
            CpuState end = s.until(CpuState.RUN, LONGEST);
            facts.put("end", end.toString());
            if (end != CpuState.RUN) {
                alarms.add("THE CPU DOES NOT RUN after the " + text + ": its state is " + end + ". " + LOOK);
                return ProbeRun.fail("the CPU is in " + end);
            }
            if (!seen) {
                alarms.add("THE " + text.toUpperCase(java.util.Locale.ROOT) + " HAD NO ANSWER. The CPU can restart later: keep the "
                        + "machine safe, and " + LOOK);
            }
            return restart.doubt() ? restart.failure() : ProbeRun.pass("");
        });
    }
}
