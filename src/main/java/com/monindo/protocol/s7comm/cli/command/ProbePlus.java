package com.monindo.protocol.s7comm.cli.command;

import static com.monindo.protocol.s7comm.cli.command.CpuTarget.await;

import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7SymbolException;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.cli.Stop;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.client.plus.BrowsePage;
import com.monindo.protocol.s7comm.client.plus.DataBlock;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import com.monindo.protocol.s7comm.client.plus.SymbolListener;
import com.monindo.protocol.s7comm.client.plus.SymbolNode;
import com.monindo.protocol.s7comm.client.plus.SymbolPlan;
import com.monindo.protocol.s7comm.client.plus.SymbolResult;
import com.monindo.protocol.s7comm.client.plus.SymbolSubscription;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** The checks of {@code probe} for S7comm-plus. They change nothing in the CPU. */
final class ProbePlus {

    /** The most variables that the run chooses by itself. */
    static final int SAMPLE = 20;
    private static final int MOST_VALUES = 100;
    private static final int MOST_SUBSCRIBED = 10;
    private static final Duration CYCLE = Duration.ofMillis(500);
    /** A name that no program should have. */
    private static final String MISSING = "\"s7-probe-missing\".\"none\"";

    private final ProbeRun run;
    private final ProbeLink link;
    private final S7PlusClient client;
    private final Stop stop;

    ProbePlus(ProbeRun run, ProbeLink link, Stop stop) {
        this.run = run;
        this.link = link;
        this.client = link.plus();
        this.stop = stop;
    }

    private void check(String name, String expected, ProbeRun.Body body) {
        if (stop.requested()) {
            run.notRun(ProbeRun.PLUS, name, "the run was stopped");
        } else {
            run.check(ProbeRun.PLUS, name, expected, body);
        }
    }

    void all(List<String> names, List<S7Address> addresses, boolean subscribe) {
        check("identity", "the identity of the CPU", facts -> {
            CpuIdentity i = await(client.identity());
            run.identity(i);
            return ProbeRun.pass(i.orderNumber() + " " + i.firmware());
        });
        check("state", "the state of the CPU", facts -> ProbeRun.pass(await(client.cpuState()).toString()));
        check("clock", "the clock of the CPU", facts -> ProbeRun.pass(await(client.readClock()).toString()));
        List<DataBlock> blocks = new ArrayList<>();
        check("data-blocks", "the data blocks", facts -> {
            blocks.addAll(await(client.dataBlocks()));
            facts.put("names", ProbeRun.text(blocks.stream().map(DataBlock::name).toList()));
            return ProbeRun.pass(blocks.size() + " data blocks");
        });
        browse();
        Map<String, Symbol> sample = new LinkedHashMap<>();
        for (String n : names) {
            check("symbol " + n, "the variable", facts -> {
                Symbol s = await(client.symbol(n));
                sample.put(s.name(), s);
                facts.put("type", ProbeRun.text(s.typeText()));
                return ProbeRun.pass("");
            });
        }
        check("symbols", "the variables", facts -> {
            List<Symbol> all = await(client.symbols());
            if (names.isEmpty()) {
                sample(all).forEach(s -> sample.put(s.name(), s));
            }
            facts.put("sample", sample.size());
            return ProbeRun.pass(all.size() + " variables");
        });
        blocks.stream().findFirst().ifPresent(b -> check("symbols-of-block", "the variables of one block",
                facts -> ProbeRun.pass(await(client.symbols(b.name())).size() + " variables of " + b.name())));
        missing();
        List<Symbol> good = reads(sample.values());
        if (good.isEmpty()) {
            run.notRun(ProbeRun.PLUS, "lists of values, without-checksums, subscribe", "no variable gives a value. Name one "
                    + "with --name");
        } else {
            lists(good);
            if (subscribe) {
                subscribe(good.subList(0, Math.min(MOST_SUBSCRIBED, good.size())));
            } else {
                run.notRun(ProbeRun.PLUS, "subscribe", "--no-subscribe is given");
            }
        }
        for (S7Address a : addresses) {
            if (a.area() == S7Area.TIMERS || a.area() == S7Area.COUNTERS || a.area() == S7Area.PERIPHERY) {
                run.notRun(ProbeRun.PLUS, "read " + a, "S7comm-plus has no addresses in this area");
            } else {
                check("read " + a, "a value", facts -> {
                    facts.put("value", ProbeRun.text(ValueText.json(a, await(client.read(a)))));
                    return ProbeRun.pass("");
                });
            }
        }
        if (!good.isEmpty()) {
            checksums(good); // The last one: it opens a second session, and a CPU can close the first one for it.
        }
    }

    private void browse() {
        check("browse", "the first level, and one level below", facts -> {
            BrowsePage top = await(client.browse());
            facts.put("entries", top.nodes().size());
            SymbolNode parent = top.nodes().stream().filter(n -> n.kind().hasEntries()).findFirst().orElse(null);
            if (parent != null) {
                facts.put("parent", ProbeRun.text(parent.name()));
                BrowsePage below = await(client.browse(parent.name(), 0));
                facts.put("entriesBelow", below.nodes().size());
                facts.put("notSupported", ProbeRun.text(below.nodes().stream()
                        .filter(n -> n.kind() == SymbolNode.Kind.NOT_SUPPORTED).map(SymbolNode::typeText).distinct().toList()));
            }
            return ProbeRun.pass("");
        });
    }

    /** One variable of each type first, one array, then others: at most {@value #SAMPLE}. */
    static List<Symbol> sample(List<Symbol> all) {
        List<Symbol> some = new ArrayList<>();
        Set<S7Type> types = EnumSet.noneOf(S7Type.class);
        List<Symbol> usable = all.stream().filter(s -> s.count() <= MOST_VALUES).toList();
        usable.stream().filter(s -> s.count() == 1 && types.add(s.type())).forEach(some::add);
        usable.stream().filter(s -> s.count() > 1).findFirst().ifPresent(some::add);
        usable.stream().filter(s -> !some.contains(s)).limit(SAMPLE).forEach(some::add);
        return List.copyOf(some.subList(0, Math.min(SAMPLE, some.size())));
    }

    private void missing() {
        check("missing-name", "a refusal: the program has no such name", facts -> {
            try {
                await(client.read(MISSING));
                return ProbeRun.fail("a name that does not exist gives a value");
            } catch (S7SymbolException e) {
                return ProbeRun.pass(ProbeRun.reason(e));
            }
        });
    }

    private List<Symbol> reads(Iterable<Symbol> sample) {
        List<Symbol> good = new ArrayList<>();
        for (Symbol s : sample) {
            check("read " + s.name(), "a value", facts -> {
                SymbolResult r = await(client.readAll(List.of(s.name()))).get(0);
                if (!r.isSuccess()) {
                    throw r.failure().orElseThrow();
                }
                facts.put("type", ProbeRun.text(s.typeText()));
                facts.put("value", ProbeRun.text(ValueText.json(s.count(), r.value())));
                facts.put("programChecked", r.programChecked());
                good.add(s);
                return ProbeRun.pass("");
            });
        }
        return good;
    }

    private static List<Object> values(List<Symbol> symbols, List<SymbolResult> results) {
        List<Object> all = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            SymbolResult r = results.get(i);
            all.add(r.isSuccess() ? ValueText.json(symbols.get(i).count(), r.value())
                    : "error: " + r.failure().map(ProbeRun::reason).orElse(""));
        }
        return all;
    }

    private List<Object> alone(List<Symbol> symbols) {
        return symbols.stream().map(s -> ValueText.json(s.count(), await(client.read(s.name())))).toList();
    }

    private void lists(List<Symbol> good) {
        List<String> names = good.stream().map(Symbol::name).toList();
        check("read-list", "the values of the single reads",
                facts -> ProbeLink.compare(() -> alone(good), () -> values(good, await(client.readAll(names))), facts));
        check("read-plan", "the values of the single reads", facts -> ProbeLink.compare(() -> alone(good),
                () -> values(good, await(client.read(SymbolPlan.of(good)))), facts));
        check("read-symbol", "the values of the reads by name", facts -> ProbeLink.compare(() -> alone(good),
                () -> good.stream().map(s -> ValueText.json(s.count(), await(client.read(s)))).toList(), facts));
    }

    /** A CPU that refuses the checksums of its own variables needs a session that sends none. */
    private void checksums(List<Symbol> good) {
        check("without-checksums", "the same values when the client sends no checksum", facts -> {
            try (S7PlusClient c = link.plus(link.plusTarget(), b -> b.sendChecksums(false))) {
                List<String> names = good.stream().map(Symbol::name).toList();
                return ProbeLink.compare(() -> alone(good), () -> values(good, await(c.readAll(names))), facts);
            }
        });
    }

    private void subscribe(List<Symbol> good) {
        check("subscribe", "the first value, sent by the CPU", facts -> {
            CountDownLatch end = new CountDownLatch(1);
            AtomicReference<S7Exception> failure = new AtomicReference<>();
            SymbolSubscription s = await(client.subscribe(good.stream().map(Symbol::name).toList(), CYCLE,
                    new SymbolListener() {
                        @Override
                        public void changed(SymbolResult result) {
                            end.countDown();
                        }

                        @Override
                        public void failed(S7Exception e) {
                            failure.set(e);
                            end.countDown();
                        }
                    }));
            try {
                return first(end, failure, link.plusTarget().timeout().plus(CYCLE));
            } finally {
                s.close();
                client.cpuState().toCompletableFuture().handle((v, e) -> null).join(); // The end goes out before the next check.
            }
        });
    }

    /** The verdict of a listener that waited for its first value. */
    static ProbeRun.Result first(CountDownLatch end, AtomicReference<S7Exception> failure, Duration most) {
        try {
            if (!end.await(most.toMillis(), TimeUnit.MILLISECONDS)) {
                return new ProbeRun.Result(ProbeRun.NO_ANSWER, "no value came");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ProbeRun.Result(ProbeRun.NO_ANSWER, "interrupted");
        }
        return failure.get() == null ? ProbeRun.pass("") : ProbeRun.verdict(failure.get());
    }
}
