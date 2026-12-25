package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.ReturnCode;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.diagnostics.DiagnosticEvent;
import com.monindo.protocol.s7comm.diagnostics.Statistics;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import com.monindo.protocol.s7comm.server.plus.SymbolWrite;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** A CPU with names of variables: S7comm-plus. */
final class NamedCpu implements Cpu {

    /** An S7-1500 whose form of password works on every Java. */
    static final CpuIdentity IDENTITY = new CpuIdentity("6ES7 512-1CK01-0AB0", "2.9.0", "s7-serve", "s7-serve", "s7-serve", "",
            "");

    private final ServeConfig config;
    private final boolean writes;
    private final Optional<String> password;
    private final KeptCertificate certificate;
    private final SymbolMemory memory;
    private final Map<List<String>, ServeConfig.Item> items = new HashMap<>();
    private S7PlusServer server;

    NamedCpu(ServeConfig config, boolean writes, Optional<String> password, KeptCertificate certificate) {
        this.config = config;
        this.writes = writes;
        this.password = password;
        this.certificate = certificate;
        List<Place.Variable> variables = new ArrayList<>();
        for (ServeConfig.Item i : config.values()) {
            variables.add((Place.Variable) i.place());
            i.statusBit().ifPresent(p -> variables.add((Place.Variable) p));
            items.put(SymbolTree.parts(name(i.place())), i);
        }
        try {
            memory = new SymbolTree(n -> {
                throw new IllegalArgumentException(n + " is there two times, or it is a structure and a variable");
            }).memory(variables);
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, e.getMessage());
        }
    }

    private static String name(Place p) {
        return ((Place.Variable) p).name();
    }

    @Override
    public void set(Place place, S7Value value) {
        memory.set(name(place), value);
    }

    @Override
    public S7Value get(Place place) {
        return memory.get(name(place));
    }

    @Override
    public Place kept(Place place) {
        return place;
    }

    @Override
    public List<String> start(Gate gate, Consumer<DiagnosticEvent> events) throws IOException {
        // The handler compares each write with the writable values.
        AccessPolicy policy = writes ? AccessPolicy.builder().allowArea(S7Area.DATA_BLOCK).allowArea(S7Area.MARKERS).build()
                : AccessPolicy.readOnly();
        S7PlusServer.Builder b = S7PlusServer.builder(config.bind()).memory(memory).policy(policy)
                .identity(config.identity().orElse(IDENTITY)).weakestSecurity(config.weakest())
                .writeHandler(w -> CompletableFuture.completedFuture(decide(gate, w).success()), DECISION)
                .onWrite(w -> stored(gate, w)).diagnostics(events::accept);
        config.allowFrom().forEach(b::allowPeers);
        password.ifPresent(p -> b.password(p.toCharArray()));
        certificate.give(b, config.stateDir());
        try {
            server = b.build();
        } catch (IllegalStateException e) {
            throw new CliException(ExitCode.USAGE, e.getMessage()); // The identity has no form of password, or needs Java 25.
        }
        server.start();
        List<String> notes = new ArrayList<>(List.of("certificate " + server.certificateSha256()));
        if (config.weakest() != SessionSecurity.TLS) {
            notes.add("public key " + server.cpuPublicKey());
        }
        return notes;
    }

    /** The value that has the variable. A client writes an array element by element. */
    private Optional<ServeConfig.Item> item(SymbolWrite w) {
        int index = w.name().endsWith("]") ? w.name().lastIndexOf('[') : w.name().length();
        return Optional.ofNullable(items.get(SymbolTree.parts(w.name().substring(0, index))));
    }

    private static Map<String, Object> line(SymbolWrite w) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("variable", w.name());
        line.put("value", ValueText.json(1, w.value()));
        return line;
    }

    private ReturnCode decide(Gate gate, SymbolWrite w) {
        Optional<ServeConfig.Item> item = item(w);
        return gate.decide(w.client(), w.name(), item.filter(ServeConfig.Item::writable).isPresent() ? Optional.empty()
                : Optional.of("it is not a value with writable"), item.stream().toList(), line(w));
    }

    private void stored(Gate gate, SymbolWrite w) {
        item(w).ifPresent(i -> gate.stored(w.client(), i, line(w)));
    }

    @Override
    public InetSocketAddress address() {
        return Objects.requireNonNull(server, "not started").address();
    }

    @Override
    public Statistics statistics() {
        return Objects.requireNonNull(server, "not started").statistics();
    }

    @Override
    public void close() {
        if (server != null) {
            server.close();
        }
    }
}
