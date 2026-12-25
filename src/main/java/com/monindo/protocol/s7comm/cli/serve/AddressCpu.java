package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.ReturnCode;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.diagnostics.DiagnosticEvent;
import com.monindo.protocol.s7comm.diagnostics.Statistics;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.S7Memory;
import com.monindo.protocol.s7comm.server.S7Server;
import com.monindo.protocol.s7comm.server.WriteEvent;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** A CPU with addresses: S7comm. */
final class AddressCpu implements Cpu {

    private final ServeConfig config;
    private final boolean writes;
    private final S7Memory memory;
    private S7Server server;

    AddressCpu(ServeConfig config, boolean writes) {
        this.config = config;
        this.writes = writes;
        this.memory = memory(config);
    }

    private static S7Address address(Place p) {
        return ((Place.Address) p).address();
    }

    private static S7Memory memory(ServeConfig config) {
        Map<Integer, Integer> blocks = new TreeMap<>(config.dataBlocks());
        Map<S7Area, Integer> areas = new EnumMap<>(S7Area.class);
        for (ServeConfig.Item i : config.values()) {
            List<Place> used = new ArrayList<>(List.of(i.place()));
            i.statusBit().ifPresent(used::add);
            for (Place p : used) {
                S7Address a = address(p);
                long end = Span.of(a).end();
                int size = Math.toIntExact(a.area().numbered() ? end : (end + 7) / 8);
                if (a.area() == S7Area.DATA_BLOCK) {
                    blocks.merge(a.dataBlock(), size, Math::max);
                } else {
                    areas.merge(a.area(), size, Math::max);
                }
            }
        }
        try {
            S7Memory.Builder b = S7Memory.builder();
            blocks.forEach(b::dataBlock);
            areas.forEach((area, size) -> {
                switch (area) {
                    case TIMERS -> b.timers(size);
                    case COUNTERS -> b.counters(size);
                    default -> b.area(area, size);
                }
            });
            return b.build();
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, "an address is over the largest memory: " + e.getMessage());
        }
    }

    private AccessPolicy policy() {
        AccessPolicy.Builder b = AccessPolicy.builder();
        if (writes) {
            for (ServeConfig.Item i : config.values()) {
                S7Address a = address(i.place());
                if (i.writable() && a.area() == S7Area.DATA_BLOCK) {
                    b.allowDataBlock(a.dataBlock());
                } else if (i.writable()) {
                    b.allowArea(a.area());
                }
            }
        }
        return b.build();
    }

    /** Every octet or bit of a write must belong to writable values: a client cannot reach the value next to one. */
    private boolean writable(Span write) {
        long at = write.first();
        while (at < write.end()) {
            long from = at;
            Optional<Span> item = config.values().stream().filter(ServeConfig.Item::writable).map(i -> Span.of(address(i.place())))
                    .filter(s -> s.sameArea(write) && s.first() <= from && from < s.end()).findFirst();
            if (item.isEmpty()) {
                return false;
            }
            at = item.get().end();
        }
        return true;
    }

    private List<ServeConfig.Item> touched(WriteEvent w) {
        return config.values().stream().filter(i -> w.touches(address(i.place()))).toList();
    }

    @Override
    public void set(Place place, S7Value value) {
        memory.set(address(place), value);
    }

    @Override
    public S7Value get(Place place) {
        return memory.get(address(place));
    }

    /** The octets of a value, so that every content can be kept; bits, timers and counters as they are. */
    @Override
    public Place kept(Place place) {
        S7Address a = address(place);
        return a.area().numbered() || a.type() == S7Type.BOOL ? place
                : new Place.Address(S7Address.octets(a.area(), a.dataBlock(), a.start(), a.octets()));
    }

    @Override
    public List<String> start(Gate gate, Consumer<DiagnosticEvent> events) throws IOException {
        S7Server.Builder b = S7Server.builder(config.bind()).memory(memory).policy(policy())
                .writeHandler(w -> CompletableFuture.completedFuture(decide(gate, w)), DECISION).onWrite(w -> stored(gate, w))
                .diagnostics(events::accept);
        config.allowFrom().forEach(b::allowPeers);
        config.identity().ifPresent(b::identity);
        server = b.build();
        server.start();
        return List.of();
    }

    private ReturnCode decide(Gate gate, WriteEvent w) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("address", w.address().toString());
        line.put("octets", w.data().hex());
        return gate.decide(w.client(), w.address().toString(), writable(Span.of(w.address())) ? Optional.empty()
                : Optional.of("a part of the address is not a value with writable"), touched(w), line);
    }

    private void stored(Gate gate, WriteEvent w) {
        for (ServeConfig.Item i : touched(w)) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("address", i.place().toString());
            try {
                line.put("value", ValueText.json(i.place().count(), get(i.place())));
            } catch (S7Exception e) {
                line.put("value", null); // The client wrote octets that are no value of the type.
            }
            gate.stored(w.client(), i, line);
        }
    }

    @Override
    public InetSocketAddress address() {
        return server.address();
    }

    @Override
    public Statistics statistics() {
        return server.statistics();
    }

    @Override
    public void close() {
        if (server != null) {
            server.close();
        }
    }
}
