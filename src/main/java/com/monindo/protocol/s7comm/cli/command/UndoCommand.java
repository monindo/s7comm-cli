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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/**
 * {@code s7 undo}. A session of the audit trail holds one change, but a session of {@code s7 checkout} holds several: then
 * each address gets the value that it had before the first change, the last changed address first.
 */
@Command(name = "undo", description = "Write back the values that a write or a checkout replaced: by default the last one. It "
        + "refuses when the CPU holds another value now.")
public final class UndoCommand extends BaseCommand {

    private static final Set<Object> WRITES = Set.of("write", "plus write", "checkout");

    @Option(names = "--session", paramLabel = "ID", description = "The write, as s7 audit shows it. Default: the last write "
            + "of a person that succeeded.")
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
        for (int i = all.size() - 1; i >= 0 && chosen == null; i--) {
            Map<String, Object> l = all.get(i);
            if (WRITES.contains(l.get("command")) && "done".equals(l.get("result")) && !"mcp".equals(l.get("via"))) {
                chosen = l.get("session");
            }
        }
        if (chosen == null) {
            throw usage("the audit trail has no write to undo");
        }
        Object id = chosen;
        List<Map<String, Object>> found = all.stream().filter(l -> id.equals(l.get("session"))).toList();
        if (found.isEmpty()) {
            throw usage("the audit trail has no session " + Text.oneLine(session));
        }
        Map<String, Object> last = found.get(found.size() - 1);
        if (!"checkout".equals(last.get("command"))) {
            return List.of(last);
        }
        Map<List<Object>, Map<String, Object>> points = new LinkedHashMap<>();
        for (Map<String, Object> l : found) {
            if ("done".equals(l.get("result"))) {
                List<Object> key = Arrays.asList(l.get("host"), l.get("address"), l.get("variable"));
                Map<String, Object> first = points.remove(key);
                Map<String, Object> net = new LinkedHashMap<>(l);
                if (first != null) {
                    net.put("before", first.get("before"));
                }
                points.put(key, net);
            }
        }
        points.values().removeIf(l -> Objects.equals(l.get("before"), l.get("value")));
        return List.copyOf(new ArrayList<>(points.values()).reversed());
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
        S7Address address = S7Address.parse(AuditTrail.text(line, "address"));
        S7Value before = Snapshot.Entry.typed(address, line.get("before"));
        S7Value sent = Snapshot.Entry.typed(address, line.get("value"));
        try (S7Client client = target.builder().build()) {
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
            S7Value sent = Snapshot.Entry.typed(v, line.get("value"));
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
    private record Back(String key, String what, int count, S7Value now, S7Value before, S7Value sent,
            SafetyGate.Change change, Supplier<CompletionStage<Void>> request) {
    }

    private Integer back(Map<String, Object> line, Target target, Back b) {
        if (b.now().equals(b.before())) {
            console().note().accept("the CPU holds the value before the write already. Nothing was sent.");
            return ExitCode.SUCCESS.code();
        }
        if (!b.now().equals(b.sent())) {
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
