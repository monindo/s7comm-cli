package com.monindo.protocol.s7comm.cli.command;

import static com.monindo.protocol.s7comm.cli.command.CpuTarget.await;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.WriteRequest;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * An address or a variable that {@code probe-write} changes for a moment.
 *
 * @param name     what the user named
 * @param address  the address, or {@code null}
 * @param symbol   the variable, or {@code null}
 * @param count    the number of values
 * @param read     reads the value
 * @param other    reads the other bits of the octet of a single bit, or {@code null}
 * @param before   the value of the plan
 * @param test     the value of the test
 * @param ways     the ways to write it; the first one also puts the value back
 */
record ProbeTarget(String name, S7Address address, Symbol symbol, int count, Supplier<S7Value> read,
        Supplier<Long> other, S7Value before, S7Value test, List<Way> ways) {

    /**
     * One way to write.
     *
     * @param protocol the protocol of the way
     * @param name     the name of the check
     * @param target   the CPU, for the audit trail
     * @param write    writes a value
     */
    record Way(String protocol, String name, Target target, Function<S7Value, CompletionStage<Void>> write) {
    }

    /** A value for the report and the audit trail. */
    Object json(S7Value v) {
        return ValueText.json(count, v);
    }

    /** The change from one value to another one, for the audit trail. */
    SafetyGate.Change change(S7Value from, S7Value to) {
        return new SafetyGate.Change("write " + name + ", value " + ValueText.text(count, to) + ", value before "
                + ValueText.text(count, from), address, symbol, json(from), json(to));
    }

    /** What the user confirms: the value moves and goes back, once for each way. */
    SafetyGate.Change plan() {
        return new SafetyGate.Change("write " + name + ", value " + ValueText.text(count, before) + ", then "
                + ValueText.text(count, test) + ", then the first value again, " + ways.size() + " times", address, symbol,
                json(before), json(test));
    }

    private static CompletionStage<Void> all(CompletionStage<List<com.monindo.protocol.s7comm.client.WriteResult>> results) {
        return results.thenCompose(l -> l.stream().flatMap(r -> r.failure().stream()).findFirst()
                .map(e -> CompletableFuture.<Void>failedFuture(e)).orElseGet(() -> CompletableFuture.completedFuture(null)));
    }

    private static CompletionStage<Void> done(CompletionStage<S7Value> verified) {
        return verified.thenApply(v -> null);
    }

    /** An address over S7comm, and over S7comm-plus too when there is a session that reads it. */
    static ProbeTarget of(ProbeLink link, S7Address a, S7Client c, S7Value now, S7Value test) {
        List<Way> ways = new ArrayList<>();
        Target t = link.classicTarget();
        ways.add(new Way(ProbeRun.S7, "write", t, v -> c.write(a, v)));
        ways.add(new Way(ProbeRun.S7, "write-list", t, v -> all(c.writeAll(List.of(new WriteRequest(a, v))))));
        ways.add(new Way(ProbeRun.S7, "write-verified", t, v -> done(c.writeVerified(a, v))));
        S7PlusClient p = link.plus();
        if (p != null && a.type() != S7Type.BOOL && same(p, a, now)) {
            ways.add(new Way(ProbeRun.PLUS, "write-address", link.plusTarget(), v -> p.write(a, v)));
            ways.add(new Way(ProbeRun.PLUS, "write-address-verified", link.plusTarget(), v -> done(p.writeVerified(a, v))));
        }
        Supplier<Long> other = a.type() == S7Type.BOOL && a.count() == 1 ? () -> await(c.readOctets(a.area(), a.dataBlock(),
                a.start(), 1)).unsigned(0, 1) & ~(1L << a.bit()) : null;
        return new ProbeTarget(a.toString(), a, null, a.count(), () -> await(c.read(a)), other, now, test, ways);
    }

    private static boolean same(S7PlusClient p, S7Address a, S7Value now) {
        try {
            return (a.area() == S7Area.DATA_BLOCK || a.area() == S7Area.MARKERS) && await(p.read(a)).equals(now);
        } catch (S7Exception | IllegalArgumentException e) {
            return false; // An optimized data block has no addresses.
        }
    }

    /** A variable over S7comm-plus. */
    static ProbeTarget of(ProbeLink link, Symbol s, S7PlusClient p, S7Value now, S7Value test) {
        Target t = link.plusTarget();
        return new ProbeTarget(s.name(), null, s, s.count(), () -> await(p.read(s.name())), null, now, test, List.of(
                new Way(ProbeRun.PLUS, "write", t, v -> p.write(s.name(), v)),
                new Way(ProbeRun.PLUS, "write-symbol", t, v -> p.write(s, v)),
                new Way(ProbeRun.PLUS, "write-verified", t, v -> done(p.writeVerified(s.name(), v))),
                new Way(ProbeRun.PLUS, "write-symbol-verified", t, v -> done(p.writeVerified(s, v)))));
    }
}
