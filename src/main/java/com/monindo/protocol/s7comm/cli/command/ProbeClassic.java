package com.monindo.protocol.s7comm.cli.command;

import static com.monindo.protocol.s7comm.cli.command.CpuTarget.await;

import com.monindo.protocol.s7comm.BlockEntry;
import com.monindo.protocol.s7comm.BlockInfo;
import com.monindo.protocol.s7comm.BlockType;
import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.Protection;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Data;
import com.monindo.protocol.s7comm.S7ErrorException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7ItemException;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.SystemStatusList;
import com.monindo.protocol.s7comm.Tsap;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.Stop;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.client.ReadPlan;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.Subscription;
import com.monindo.protocol.s7comm.client.Watch;
import com.monindo.protocol.s7comm.client.WatchListener;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** The checks of {@code probe} for S7comm. They change nothing in the CPU. */
final class ProbeClassic {

    /** A data block that no program should have. */
    static final int MISSING_BLOCK = 65_000;
    private static final int MOST_BLOCKS = 5;
    private static final int MOST_OCTETS = 4_096;
    private static final int MOST_SUBSCRIBED = 10;
    private static final Duration INTERVAL = Duration.ofMillis(500);
    /** The identification of the module, and the list of the lists. */
    private static final int[] STATUS_LISTS = {0x0000, 0x0011, 0x001C};

    private final ProbeRun run;
    private final ProbeLink link;
    private final S7Client client;
    private final Stop stop;

    ProbeClassic(ProbeRun run, ProbeLink link, Stop stop) {
        this.run = run;
        this.link = link;
        this.client = link.classic();
        this.stop = stop;
    }

    private void check(String name, String expected, ProbeRun.Body body) {
        if (stop.requested()) {
            run.notRun(ProbeRun.S7, name, "the run was stopped");
        } else {
            run.check(ProbeRun.S7, name, expected, body);
        }
    }

    void all(List<S7Address> named, boolean subscribe, boolean password, Console console) {
        types();
        services();
        if (password) {
            password(console);
        }
        List<S7Address> read = reads(named);
        missing();
        if (read.isEmpty()) {
            run.notRun(ProbeRun.S7, "lists of values, watch", "no address gives a value. Name one, for example DB1.DBW0:INT");
        } else {
            lists(read);
            watch(read);
        }
        List<S7Address> blocks = read.stream().filter(a -> a.area() == S7Area.DATA_BLOCK).toList();
        if (blocks.isEmpty()) {
            run.notRun(ProbeRun.S7, "range-reads, subscribe", "they need an address of a data block, for example DB1.DBW0:INT");
        } else {
            ranges(blocks);
            if (subscribe) {
                subscribe(blocks.subList(0, Math.min(MOST_SUBSCRIBED, blocks.size())));
            } else {
                run.notRun(ProbeRun.S7, "subscribe", "--no-subscribe is given");
            }
        }
        blocks();
    }

    private void types() {
        if (link.classicTarget().remote().equals(Tsap.of(link.classicTarget().type(), link.classicTarget().rack(),
                slot(link.classicTarget())))) {
            for (ConnectionType t : ConnectionType.values()) {
                check("connection-type " + t.name().toLowerCase(java.util.Locale.ROOT), "the CPU grants this kind of connection",
                        facts -> {
                            try (S7Client c = link.classic(link.classicTarget(), b -> b.rackSlot(link.classicTarget().rack(),
                                    slot(link.classicTarget())).connectionType(t))) {
                                facts.put("pduLength", await(c.connect()).pduLength());
                                return ProbeRun.pass("");
                            }
                        });
            }
        } else {
            run.notRun(ProbeRun.S7, "connection types", "--tsaps replaces them");
        }
    }

    /** The slot in the TSAP of the CPU: its five low bits. */
    private static int slot(Target t) {
        String[] octets = t.remote().toString().split("\\.");
        return Integer.parseInt(octets[octets.length - 1], 16) & 0x1F;
    }

    private void services() {
        check("identity", "the identity of the CPU", facts -> {
            CpuIdentity i = await(client.identity());
            run.identity(i);
            return ProbeRun.pass(i.orderNumber() + " " + i.firmware());
        });
        check("state", "the state of the CPU", facts -> ProbeRun.pass(await(client.cpuState()).toString()));
        check("protection", "the protection level", facts -> {
            Protection p = await(client.protection());
            facts.put("selectorLevel", p.selectorLevel());
            facts.put("parameterizedLevel", p.parameterizedLevel());
            facts.put("validLevel", p.validLevel());
            facts.put("modeSelector", p.modeSelector());
            facts.put("startupSwitch", p.startupSwitch());
            return ProbeRun.pass("");
        });
        check("clock", "the clock of the CPU", facts -> ProbeRun.pass(await(client.readClock()).toString()));
        for (int id : STATUS_LISTS) {
            check(String.format("status-list %04x", id), "records of the list", facts -> {
                SystemStatusList l = await(client.readStatusList(id, 0));
                facts.put("records", l.records().size());
                facts.put("first", l.records().isEmpty() ? null : ProbeRun.text(l.records().get(0).hex()));
                return ProbeRun.pass("");
            });
        }
    }

    /** The password goes to the CPU without protection: only an option of the user permits it. */
    private void password(Console console) {
        String word = console.env(PlusSession.PASSWORD).orElse("");
        if (word.isEmpty()) {
            run.notRun(ProbeRun.S7, "password", "S7_PASSWORD is not in the environment");
            return;
        }
        check("password", "the CPU accepts the password, then ends the access", facts -> {
            await(client.authenticate(word.toCharArray()));
            await(client.endAuthentication());
            return ProbeRun.pass("");
        });
    }

    /** The addresses that give a value, each read alone. */
    private List<S7Address> reads(List<S7Address> named) {
        List<S7Address> addresses = new ArrayList<>(named);
        if (named.isEmpty()) {
            for (S7Area a : List.of(S7Area.MARKERS, S7Area.INPUTS, S7Area.OUTPUTS)) {
                addresses.add(S7Address.octets(a, 0, 0, 1));
            }
        }
        List<S7Address> good = new ArrayList<>();
        for (S7Address a : addresses) {
            check("read " + a, "a value", facts -> {
                facts.put("value", ProbeRun.text(ValueText.json(a, await(client.read(a)))));
                good.add(a);
                return ProbeRun.pass("");
            });
        }
        return good;
    }

    private void missing() {
        S7Address a = S7Address.octets(S7Area.DATA_BLOCK, MISSING_BLOCK, 0, 1);
        check("missing-block", "a refusal: the CPU has no such block", facts -> {
            try {
                await(client.read(a));
                return ProbeRun.fail("the CPU gives a value of DB" + MISSING_BLOCK);
            } catch (S7ItemException | S7ErrorException e) {
                return ProbeRun.pass(ProbeRun.reason(e));
            }
        });
    }

    private static List<Object> values(List<ReadResult> results) {
        return results.stream().map(r -> r.isSuccess() ? ValueText.json(r.address(), r.value())
                : (Object) ("error: " + r.failure().map(ProbeRun::reason).orElse(""))).toList();
    }

    private List<Object> alone(List<S7Address> addresses) {
        return addresses.stream().map(a -> ValueText.json(a, await(client.read(a)))).toList();
    }

    private void lists(List<S7Address> read) {
        check("read-list", "the values of the single reads",
                facts -> ProbeLink.compare(() -> alone(read), () -> values(await(client.readAll(read))), facts));
        check("read-plan", "the values of the single reads",
                facts -> ProbeLink.compare(() -> alone(read), () -> values(await(client.read(ReadPlan.of(read)))), facts));
        S7Address a = read.stream().filter(x -> x.type() != S7Type.BOOL && x.type() != S7Type.TIMER
                && x.type() != S7Type.COUNTER).findFirst().orElse(null);
        if (a == null) {
            run.notRun(ProbeRun.S7, "read-octets", "it needs an address of whole octets");
            return;
        }
        check("read-octets", "the octets of the value", facts -> ProbeLink.compare(
                () -> List.of(await(client.readAll(List.of(a))).get(0).octets().map(S7Data::hex).orElse("none")),
                () -> List.of(await(client.readOctets(a.area(), a.dataBlock(), a.start(), a.octets())).hex()), facts));
    }

    /** The short address form, which only some CPUs have. */
    private void ranges(List<S7Address> blocks) {
        check("range-reads", "the values of the single reads, with the short address form", facts -> {
            try (S7Client c = link.classic(link.classicTarget(), b -> b.rangeReads(true))) {
                List<ReadResult> first = await(c.readAll(blocks));
                S7Exception refusal = first.stream().flatMap(r -> r.failure().stream()).findFirst().orElse(null);
                return refusal != null ? ProbeRun.verdict(refusal)
                        : ProbeLink.compare(() -> alone(blocks), () -> values(await(c.readAll(blocks))), facts);
            }
        });
    }

    /** Waits for the first value of a listener. */
    private static final class First implements WatchListener {

        private final CountDownLatch end = new CountDownLatch(1);
        private final AtomicReference<S7Exception> failure = new AtomicReference<>();

        @Override
        public void changed(ReadResult result) {
            end.countDown();
        }

        @Override
        public void failed(S7Exception e) {
            failure.set(e);
            end.countDown();
        }

        ProbeRun.Result result(Duration most) {
            return ProbePlus.first(end, failure, most);
        }
    }

    private void watch(List<S7Address> read) {
        check("watch", "the first value", facts -> {
            First first = new First();
            Watch w = client.watch(read.subList(0, Math.min(MOST_SUBSCRIBED, read.size())), INTERVAL, first);
            try {
                return first.result(link.classicTarget().timeout().plus(INTERVAL));
            } finally {
                w.close();
            }
        });
    }

    private void subscribe(List<S7Address> blocks) {
        check("subscribe", "the first value, sent by the CPU", facts -> {
            First first = new First();
            Subscription s = await(client.subscribe(blocks, INTERVAL, first));
            try {
                return first.result(link.classicTarget().timeout().plus(INTERVAL));
            } finally {
                s.close();
                client.cpuState().toCompletableFuture().handle((v, e) -> null).join(); // The end goes out before the next check.
            }
        });
    }

    private void blocks() {
        check("block-count", "the number of blocks of each type", facts -> {
            await(client.countBlocks()).forEach((t, n) -> facts.put(t.toString(), n));
            return ProbeRun.pass("");
        });
        List<BlockEntry> entries = new ArrayList<>();
        check("block-list", "the data blocks", facts -> {
            entries.addAll(await(client.listBlocks(BlockType.DB)));
            facts.put("numbers", ProbeRun.text(entries.stream().map(BlockEntry::number).toList()));
            return ProbeRun.pass(entries.size() + " data blocks");
        });
        if (entries.isEmpty()) {
            run.notRun(ProbeRun.S7, "block-info, upload, long-read", "the CPU lists no data block");
            return;
        }
        BlockInfo[] longest = new BlockInfo[1];
        check("block-info", "the sizes and dates of the first data blocks", facts -> {
            for (BlockEntry e : entries.subList(0, Math.min(MOST_BLOCKS, entries.size()))) {
                BlockInfo i = await(client.blockInfo(BlockType.DB, e.number()));
                facts.put("DB" + e.number(), ProbeRun.text(i.workMemory() + " octets, " + e.languageName() + ", "
                        + i.codeChanged()));
                if (longest[0] == null || i.workMemory() > longest[0].workMemory()) {
                    longest[0] = i;
                }
            }
            return ProbeRun.pass("");
        });
        longRead(longest[0]);
        check("upload", "the octets of the first data block", facts -> {
            S7Data d = await(client.uploadBlock(BlockType.DB, entries.get(0).number()));
            facts.put("octets", d.length());
            facts.put("sha256", sha256(d)); // The block itself is not in the report: it is the program of the user.
            return ProbeRun.pass("");
        });
    }

    private void longRead(BlockInfo block) {
        int pdu = link.info().pduLength();
        if (block == null || block.workMemory() <= pdu) {
            run.notRun(ProbeRun.S7, "long-read", "no data block is longer than one message");
            return;
        }
        int count = Math.min(MOST_OCTETS, block.workMemory());
        check("long-read", "a value longer than one message", facts -> {
            facts.put("octets", count);
            return ProbeRun.pass(await(client.readOctets(S7Area.DATA_BLOCK, block.block().number(), 0, count)).length()
                    + " octets");
        });
    }

    private static String sha256(S7Data d) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(d.bytes()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
