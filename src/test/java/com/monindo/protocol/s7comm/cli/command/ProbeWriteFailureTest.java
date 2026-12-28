package com.monindo.protocol.s7comm.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Data;
import com.monindo.protocol.s7comm.S7TimeoutException;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.Stop;
import com.monindo.protocol.s7comm.client.plus.DataBlock;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/** {@code probe-write} when the library fails in a way that nobody expects: the value still goes back. */
class ProbeWriteFailureTest {

    @TempDir
    Path dirs;
    private final StringWriter err = new StringWriter();
    private S7Value held = S7Value.int16(7);
    private final AtomicInteger sent = new AtomicInteger();

    private ProbeWriteCommand command() {
        Map<String, String> env = Map.of("S7_STATE_DIR", dirs.toString(), "HOME", dirs.toString());
        PrintWriter w = new PrintWriter(err, true);
        ProbeWriteCommand c = new ProbeWriteCommand(Console.of(w, w, false, q -> Optional.empty(), InputStream::nullInputStream,
                env));
        new CommandLine(c).parseArgs("127.0.0.1", "--audit-file", dirs.resolve("audit.jsonl").toString());
        return c;
    }

    private ProbeTarget target(Supplier<S7Value> read) {
        S7Address a = S7Address.parse("DB1.DBW0:INT");
        Target t = new Target("cpu", "127.0.0.1", 102, 0, com.monindo.protocol.s7comm.ConnectionType.PG,
                com.monindo.protocol.s7comm.Tsap.parse("01.00"), com.monindo.protocol.s7comm.Tsap.parse("01.01"),
                Duration.ofMillis(100), false, Map.of(), Optional.empty(), null);
        return new ProbeTarget("DB1.DBW0:INT", a, null, 1, read, null, S7Value.int16(7), S7Value.int16(8),
                List.of(new ProbeTarget.Way(ProbeRun.S7, "write", t, v -> {
                    held = v;
                    return sent.incrementAndGet() == 1 ? CompletableFuture.failedFuture(new NullPointerException("odd"))
                            : CompletableFuture.completedFuture(null);
                })));
    }

    @Test
    void theValueGoesBackAfterAnUnexpectedFailure() throws Exception {
        ProbeWriteCommand c = command();
        ProbeTarget t = target(() -> held);
        ProbeRun.Result r = c.way(t, t.ways().get(0), new HashMap<>());
        assertThat(r.outcome()).isEqualTo(ProbeRun.FAIL);
        assertThat(held.asLong()).isEqualTo(7);
        assertThat(c.notRestored).isEmpty();
        assertThat(Files.readString(dirs.resolve("audit.jsonl"))).contains("\"unknown\":true");
    }

    @Test
    void readsThatFailDoNotEndTheRun() {
        ProbeWriteCommand c = command();
        boolean[] broken = {true};
        AtomicInteger reads = new AtomicInteger();
        ProbeTarget t = target(() -> {
            if (reads.incrementAndGet() > 1 && broken[0]) { // Only the read before the write works.
                throw new IllegalStateException("odd");
            }
            return held;
        });
        c.rows.add(new HashMap<>());
        assertThat(c.way(t, t.ways().get(0), new HashMap<>()).outcome()).isEqualTo(ProbeRun.FAIL);
        try (Stop stop = new Stop(x -> {
        }, Duration.ofSeconds(1), "")) {
            c.last(List.of(t), stop);
            assertThat(c.notRestored).hasSize(1);
            assertThat(held.asLong()).isEqualTo(8);
            broken[0] = false; // The CPU can be read again: the way back runs at the end.
            c.last(List.of(t), stop);
            assertThat(held.asLong()).isEqualTo(7);
            assertThat(c.notRestored).isEmpty();
        }
    }

    @Test
    void theBlockOfAVariableIsKnown() {
        List<DataBlock> all = List.of(new DataBlock(3, "Tank", true), new DataBlock(4, "Tank 1", true));
        assertThat(ProbeWriteCommand.block(named("Tank.level"), all)).isEqualTo(3);
        assertThat(ProbeWriteCommand.block(named("\"Tank 1\".level"), all)).isEqualTo(4);
        assertThat(ProbeWriteCommand.block(named("Tanks.level"), all)).isEqualTo(-1);
        List<DataBlock> dots = List.of(new DataBlock(7, "A.B", true), new DataBlock(3, "A", true));
        assertThat(ProbeWriteCommand.block(named("A.B.c"), dots)).isEqualTo(3);
        assertThat(ProbeWriteCommand.block(named("\"A.B\".c"), dots)).isEqualTo(7);
    }

    private static ProbeTarget named(String name) {
        return new ProbeTarget(name, null, null, 1, null, null, null, null, List.of());
    }

    @Test
    void theFormOfAValue() {
        S7Value half = S7Value.of(S7Type.S5TIME, Duration.ofMillis(500));
        assertThat(ProbeValues.sameForm(half, S7Data.ofHex("0050"))).isTrue();
        assertThat(ProbeValues.sameForm(half, S7Data.ofHex("1005"))).isFalse();
        assertThat(ProbeValues.sameForm(S7Value.of(S7Type.S5TIME, Duration.ofSeconds(20)), S7Data.ofHex("1200"))).isTrue();
        S7Value day = S7Value.of(S7Type.DATE_AND_TIME, java.time.LocalDateTime.of(2026, 12, 26, 1, 2, 3));
        assertThat(ProbeValues.sameForm(day, S7Data.ofHex("2612260102030007"))).isTrue();
        assertThat(ProbeValues.sameForm(day, S7Data.ofHex("2612260102030000"))).isFalse();
        assertThat(ProbeValues.sameForm(day, S7Data.empty())).isFalse();
    }

    private ProbeTarget target(String address, String protocol, long test, Supplier<S7Value> read, Consumer<S7Value> write) {
        S7Address a = S7Address.parse(address);
        ProbeTarget.Way w = target(read).ways().get(0);
        return new ProbeTarget(address, a, null, 1, read, null, S7Value.of(a.type(), 7L), S7Value.of(a.type(), test),
                List.of(new ProbeTarget.Way(protocol, "write", w.target(), v -> {
                    write.accept(v);
                    return CompletableFuture.completedFuture(null);
                })));
    }

    private static void last(ProbeWriteCommand c, ProbeTarget... targets) {
        for (int i = 0; i < targets.length; i++) {
            c.rows.add(new HashMap<>());
        }
        try (Stop stop = new Stop(x -> {
        }, Duration.ofSeconds(1), "")) {
            c.last(List.of(targets), stop);
        }
    }

    private static void write(ProbeWriteCommand c, ProbeTarget t) {
        c.way(t, t.ways().get(0), new HashMap<>());
    }

    /** One connection is silent at the end: the value of the other one still goes back. */
    @Test
    void aSilentTargetDoesNotKeepAnotherOne() {
        ProbeWriteCommand c = command();
        boolean[] end = new boolean[1];
        AtomicInteger reads = new AtomicInteger();
        ProbeTarget silent = target("DB1.DBW4:INT", ProbeRun.S7, 8, () -> {
            if (end[0]) {
                throw new S7TimeoutException("silent");
            }
            return S7Value.int16(7);
        }, v -> {
        });
        ProbeTarget other = target("DB1.DBW2:INT", ProbeRun.PLUS, 8, () -> {
            if (reads.incrementAndGet() > 1 && !end[0]) {
                throw new S7TimeoutException("silent");
            }
            return held;
        }, v -> held = v);
        write(c, silent);
        write(c, other);
        assertThat(held.asLong()).isEqualTo(8);
        end[0] = true;
        last(c, silent, other);
        assertThat(held.asLong()).isEqualTo(7);
        assertThat(c.notRestored.toString()).doesNotContain("DB1.DBW2");
    }

    /** Two targets share an octet: the first one is good as soon as the second one is back. */
    @Test
    void targetsThatShareOctetsAreReadAfterTheWayBack() {
        ProbeWriteCommand c = command();
        boolean[] broken = new boolean[1];
        ProbeTarget low = target("DB1.DBB1", ProbeRun.S7, 6, () -> S7Value.of(S7Type.BYTE, held.asLong() & 0xFF),
                v -> held = S7Value.int16((int) v.asLong()));
        ProbeTarget word = target("DB1.DBW0:INT", ProbeRun.S7, 8, () -> {
            if (broken[0]) {
                throw new S7TimeoutException("silent");
            }
            return held;
        }, v -> {
            held = v;
            broken[0] = v.asLong() == 8;
        });
        write(c, low);
        write(c, word);
        assertThat(c.notRestored).hasSize(1);
        broken[0] = false;
        last(c, low, word);
        assertThat(held.asLong()).isEqualTo(7);
        assertThat(c.notRestored).isEmpty();
    }

    /** The client refuses the value: nothing was sent, and nothing is in doubt. */
    @Test
    void aValueThatTheClientRefusesLeavesNoDoubt() throws Exception {
        ProbeWriteCommand c = command();
        ProbeTarget w = target(() -> held);
        ProbeTarget t = new ProbeTarget(w.name(), w.address(), null, 1, w.read(), null, w.before(), w.test(), List.of(
                new ProbeTarget.Way(ProbeRun.PLUS, "write", w.ways().get(0).target(),
                        v -> CompletableFuture.failedFuture(new IllegalArgumentException("too long")))));
        write(c, t);
        last(c, t);
        assertThat(c.notRestored).isEmpty();
        assertThat(Files.readString(dirs.resolve("audit.jsonl"))).doesNotContain("unknown");
    }
}
