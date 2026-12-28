package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.Tsap;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import java.util.stream.Stream;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/**
 * {@code s7 undo}. A session of the audit trail holds one change, but a session of {@code s7 checkout} or {@code s7 probe-write} holds several: then
 * each address gets the value that it had before the first change, the last changed address first.
 */
@Command(name = "undo", description = "Write back the values that a write, a checkout or a probe-write replaced: by default "
        + "the last one. After a checkout or a probe-write that was stopped, it also takes a write without an answer. It refuses "
        + "when the CPU holds another value now.")
public final class UndoCommand extends BaseCommand {

    private static final Set<Object> WRITES = Set.of("write", "plus write", "checkout", "probe-write");
    /** The commands that write several times in one session. */
    private static final Set<Object> SEVERAL = Set.of("checkout", "probe-write");
    /** A key of this command only, never in the file. */
    private static final String POSSIBLE = "possible values";
    /** Whether the CPU can hold a part of a value. */
    private static final String PART = "possible part";

    @Option(names = "--session", paramLabel = "ID", description = "The write, as s7 audit shows it. Default: the last write "
            + "of a person that succeeded, or the last checkout or probe-write that can have changed a value.")
    private String session;

    @Option(names = "--site", paramLabel = "PROFILE", description = "The site profile of the write. Also with S7_SITE in the "
            + "environment.")
    private String site;

    @Mixin
    private SafetyGate gate;

    @Mixin
    private ProgramCheck program;

    /** Makes the command. */
    public UndoCommand(Console console) {
        super(console);
    }

    private static CliException usage(String message) {
        return new CliException(ExitCode.USAGE, message + ". Nothing was sent.");
    }

    /** The changes to undo, the last one first. */
    private List<Map<String, Object>> lines() {
        List<Map<String, Object>> all = AuditTrail.read(gate.auditFile(console()));
        Object chosen = session;
        Object nothing = null; // The newest session of several writes that left no change.
        Set<Object> seen = new HashSet<>();
        Map<Object, List<Map<String, Object>>> sessions = new HashMap<>();
        all.forEach(l -> sessions.computeIfAbsent(l.get("session"), k -> new ArrayList<>()).add(l));
        for (int i = all.size() - 1; i >= 0 && chosen == null; i--) {
            Map<String, Object> l = all.get(i);
            if (!WRITES.contains(l.get("command")) || "mcp".equals(l.get("via"))) {
                continue;
            }
            if (!SEVERAL.contains(l.get("command"))) {
                chosen = "done".equals(l.get("result")) ? l.get("session") : null;
            } else if (seen.add(l.get("session"))) {
                chosen = left(sessions.get(l.get("session"))).isEmpty() ? null : l.get("session");
                nothing = nothing == null ? l.get("session") : nothing;
            }
        }
        chosen = chosen == null ? nothing : chosen;
        if (chosen == null) {
            throw usage("the audit trail has no write to undo");
        }
        List<Map<String, Object>> found = sessions.getOrDefault(chosen, List.of());
        if (found.isEmpty()) {
            throw usage("the audit trail has no session " + Text.oneLine(session));
        }
        Map<String, Object> last = found.get(found.size() - 1);
        if (!SEVERAL.contains(last.get("command"))) {
            return List.of(last);
        }
        return left(found);
    }

    /** What a session of several writes can have left in the CPU, the last changed address or variable first. */
    private static List<Map<String, Object>> left(List<Map<String, Object>> found) {
        Map<List<Object>, Point> points = new LinkedHashMap<>();
        for (Map<String, Object> l : found) {
            if (l.get("before") != null && l.get("value") != null) {
                Point p = points.remove(key(l));
                p = p == null ? new Point() : p;
                p.add(l);
                points.put(key(l), p);
            }
        }
        points.values().forEach(Point::end);
        return new ArrayList<>(points.values()).reversed().stream().filter(Point::changed).map(Point::line).toList();
    }

    private static List<Object> key(Map<String, Object> line) {
        return Arrays.asList(line.get("host"), line.get("address"), line.get("variable"));
    }

    /**
     * What a session can have left at one address or variable. The value that goes back is the one before the first write that can have
     * changed the CPU, whatever the CPU held later: a program can limit a value, and another write can share its octets. If somebody else
     * wrote after the last write, the CPU holds no value of the session, and undo refuses.
     */
    private static final class Point {
        private Map<String, Object> line;
        private Object before;
        /** The last value that the CPU confirmed, if there is one. */
        private Object confirmed;
        /** Values that the CPU can have taken without an answer, or can take later. */
        private final Set<Object> late = new LinkedHashSet<>();
        /** A line "asked" whose result is not known yet. */
        private Map<String, Object> asked;

        void add(Map<String, Object> l) {
            if ("asked".equals(l.get("result"))) {
                end();
                asked = l;
                return;
            }
            asked = null; // This line is its result.
            if ("done".equals(l.get("result"))) {
                sent(l);
                confirmed = l.get("value");
            } else if (Boolean.TRUE.equals(l.get("unknown"))) {
                sent(l);
                late.add(l.get("value"));
            } // Else the CPU refused, and nothing changed.
        }

        /** Without a result, the CPU can have the value: the process ended, or the audit trail could not be written. */
        void end() {
            if (asked != null) {
                sent(asked);
                late.add(asked.get("value"));
                asked = null;
            }
        }

        private void sent(Map<String, Object> l) {
            if (line == null) {
                line = new LinkedHashMap<>(l);
                before = l.get("before");
            } else if (!classic(line) && classic(l)) {
                line.put("connection", l.get("connection")); // Undo reads and writes an address over S7comm.
            }
            late.remove(l.get("before")); // The CPU took it: it does not come later.
        }

        private static boolean classic(Map<String, Object> l) {
            return l.get("connection") instanceof Map<?, ?> c && c.get("tsaps") != null;
        }

        private List<Object> possible() {
            return Stream.concat(Stream.ofNullable(confirmed), late.stream()).filter(v -> !Objects.equals(v, before)).distinct()
                    .toList();
        }

        boolean changed() {
            return !possible().isEmpty();
        }

        /** The line that takes everything back, with each value that the CPU can hold. */
        Map<String, Object> line() {
            line.put("before", before);
            line.put("value", possible().get(0));
            line.put("result", "done");
            line.put(POSSIBLE, possible());
            line.put(PART, !late.isEmpty());
            return line;
        }
    }

    /**
     * Whether a long value is there in part: the elements up to one of them come from one value, and the others from the other value.
     * The client writes them in this order.
     */
    private static boolean part(S7Value now, S7Value before, S7Value sent) {
        return starts(now, before, sent) || starts(now, sent, before);
    }

    private static boolean starts(S7Value now, S7Value first, S7Value rest) {
        int n = now.count();
        if (first.count() != n || rest.count() != n) {
            return false;
        }
        int i = 0;
        while (i < n && now.elements().get(i).equals(first.elements().get(i))) {
            i++;
        }
        return now.elements().subList(i, n).equals(rest.elements().subList(i, n));
    }

    /** A value of several messages is in the trail of probe-write only if the user permitted them. */
    private static boolean split(Map<String, Object> line) {
        return "probe-write".equals(line.get("command"));
    }

    /** The CPU of the line, with the connection of that time: the profile can have changed since. */
    private Target target(Map<String, Object> line, Optional<SiteProfile> profile) {
        if (line.get("connection") instanceof Map<?, ?> c && c.get("host") instanceof String host
                && c.get("port") instanceof Long port) {
            Optional<PlusSession> plus = PlusSession.of(c);
            if (plus.isPresent()) {
                return new Target(AuditTrail.text(line, "host"), host, port.intValue(), 0, ConnectionType.PG, null, null,
                        Duration.ofSeconds(5), false, Map.of(), profile, plus.get());
            }
            if (c.get("tsaps") instanceof String tsaps && tsaps.contains(",")) {
                String[] two = tsaps.split(",", 2);
                return new Target(AuditTrail.text(line, "host"), host, port.intValue(), 0, ConnectionType.PG,
                        Tsap.parse(two[0]), Tsap.parse(two[1]), Duration.ofSeconds(3), false, Map.of(), profile, null);
            }
        }
        throw usage("the line of the audit trail has no connection");
    }

    @Override
    public Integer call() {
        List<Map<String, Object>> lines = lines();
        if (lines.isEmpty()) {
            console().note().accept("the session left no value changed. Nothing was sent.");
            return ExitCode.SUCCESS.code();
        }
        if (lines.size() == 1) {
            return one(lines.get(0));
        }
        // Each address has its own result: one that holds another value now must not keep the others from their way back.
        int failed = 0;
        for (Map<String, Object> line : lines) {
            try {
                one(line);
            } catch (S7Exception | CliException e) {
                failed++;
                console().note().accept("s7: " + Text.oneLine(AuditTrail.text(line, "change")) + ": "
                        + Text.oneLine(e.getMessage()));
            }
        }
        return code(failed, lines.size());
    }

    private Integer one(Map<String, Object> line) {
        if (!"done".equals(line.get("result"))) {
            throw usage("the change did not succeed: " + Text.oneLine(AuditTrail.text(line, "result")));
        }
        boolean named = line.get("variable") instanceof String;
        if (!named && !(line.get("address") instanceof String) || line.get("before") == null || line.get("value") == null) {
            throw usage("this change cannot be written back: " + Text.oneLine(AuditTrail.text(line, "change")));
        }
        Optional<SiteProfile> profile = CpuOptions.profile(console(), site);
        String made = AuditTrail.text(line, "site");
        if (!profile.map(SiteProfile::name).orElse("").equals(made)) {
            throw usage(made.isEmpty() ? "the write was made without a site profile: run undo without one"
                    : "the write was made with the site profile " + Text.oneLine(made) + ": give the same --site");
        }
        Target target = target(line, profile);
        return named ? variable(line, target) : address(line, target);
    }

    private Integer address(Map<String, Object> line, Target target) {
        if (target.plus() != null) {
            throw usage("the audit trail has no connection of S7comm for " + Text.oneLine(AuditTrail.text(line, "address")));
        }
        S7Address address = S7Address.parse(AuditTrail.text(line, "address"));
        S7Value before = Snapshot.Entry.typed(address, line.get("before"));
        List<S7Value> sent = sent(line).map(v -> Snapshot.Entry.typed(address, v)).toList();
        try (S7Client client = target.builder().allowSplitWrites(split(line)).build()) {
            S7Value now = CpuTarget.await(client.read(address));
            return back(line, target, new Back("address", address.toString(), address.count(), now, before, sent,
                    new SafetyGate.Change(question(address.toString(), address.count(), before, now), address, null,
                            ValueText.json(address, now), ValueText.json(address, before)),
                    () -> client.write(address, before)));
        }
    }

    /** Over S7comm-plus: with the certificate and the user of the write, and the password of the environment. */
    private Integer variable(Map<String, Object> line, Target target) {
        String name = AuditTrail.text(line, "variable");
        try (S7PlusClient client = target.plus().builder(console(), target.host(), target.port(), target.timeout(), program.unchecked())
                .build()) {
            CpuTarget.await(client.connect());
            Symbol s = Snapshot.symbol(client, name).filter(x -> x.typeText().equals(line.get("type"))).orElseThrow(
                    () -> new CliException(ExitCode.REFUSED, "refused: the CPU has no variable " + Text.oneLine(name)
                            + " of the type of the write now. Nothing was sent."));
            Snapshot.Variable v = new Snapshot.Variable(s.name(), s.type(), s.count());
            S7Value before = Snapshot.Entry.typed(v, line.get("before"));
            List<S7Value> sent = sent(line).map(x -> Snapshot.Entry.typed(v, x)).toList();
            S7Value now = CpuTarget.await(client.read(s.name()));
            return back(line, target, new Back("variable", s.name(), s.count(), now, before, sent,
                    new SafetyGate.Change(question(s.name(), s.count(), before, now), null, s,
                            ValueText.json(s.count(), now), ValueText.json(s.count(), before)),
                    () -> client.write(s, before)));
        }
    }

    private static String question(String what, int count, S7Value before, S7Value now) {
        return "write back " + what + ", value " + ValueText.text(count, before) + ", value before "
                + ValueText.text(count, now);
    }

    /** What goes back, and how. */
    private record Back(String key, String what, int count, S7Value now, S7Value before, List<S7Value> sent,
            SafetyGate.Change change, Supplier<CompletionStage<Void>> request) {
    }

    /** The values that the CPU can hold after the write. */
    private static Stream<?> sent(Map<String, Object> line) {
        return line.get(POSSIBLE) instanceof List<?> l ? l.stream() : Stream.of(line.get("value"));
    }

    private Integer back(Map<String, Object> line, Target target, Back b) {
        if (b.now().equals(b.before())) {
            console().note().accept("the CPU holds the value before the write already. Nothing was sent.");
            return ExitCode.SUCCESS.code();
        }
        if (!b.sent().contains(b.now()) && !(Boolean.TRUE.equals(line.get(PART))
                && b.sent().stream().anyMatch(v -> part(b.now(), b.before(), v)))) {
            throw new CliException(ExitCode.REFUSED, "refused: " + Text.oneLine(b.what()) + " holds " + Text.oneLine(
                    ValueText.text(b.count(), b.now())) + " now, not the value of the write. Nothing was sent.");
        }
        if (!gate.confirm(console(), target, List.of(b.change()))) {
            return ExitCode.SUCCESS.code();
        }
        gate.send(console(), "undo", target, b.change(), b.request());
        Map<String, Object> d = document("undo");
        d.put("host", target.name());
        d.put("session", line.get("session"));
        d.put(b.key(), b.what());
        d.put("before", b.change().before());
        d.put("sent", b.change().value());
        emit(new Table("HOST", b.key().toUpperCase(Locale.ROOT), "BEFORE", "SENT").row(target.name(), b.what(),
                ValueText.text(b.count(), b.now()), ValueText.text(b.count(), b.before())), d);
        return ExitCode.SUCCESS.code();
    }
}
