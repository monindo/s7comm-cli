package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.BlockEntry;
import com.monindo.protocol.s7comm.BlockType;
import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.Delivery;
import com.monindo.protocol.s7comm.MalformedMessageException;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7ErrorException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7ItemException;
import com.monindo.protocol.s7comm.S7PlusErrorException;
import com.monindo.protocol.s7comm.S7SymbolException;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import com.monindo.protocol.s7comm.client.plus.SymbolResult;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The identity of a CPU, and values of it, at one time.
 *
 * @param time     when the values were read
 * @param host     the CPU, as the command line gave it
 * @param identity what the CPU says about itself; empty when it refuses
 * @param values   the values, in the order of the request
 */
record Snapshot(String time, String host, Map<String, Object> identity, List<Entry> values) {

    static final String SCHEMA = "s7comm-cli/snapshot/1";
    private static final JsonReader.Limits LIMITS = new JsonReader.Limits(64 << 20, 16, 20_000_000, 1 << 20);
    private static final long MAX_OCTETS = 64L << 20;

    /**
     * What a value is the value of, without an address: a variable that S7comm-plus reads by its name.
     *
     * @param name  the name in the CPU
     * @param type  the data type, or {@code null} when it was not read
     * @param count the number of values
     */
    record Variable(String name, S7Type type, int count) {
    }

    /**
     * One address, or one variable.
     *
     * @param name    its name in the site profile, or {@code null}
     * @param address the address, or {@code null} for a variable
     * @param variable the variable, or {@code null} for an address
     * @param value   the value as JSON, or {@code null} when it failed
     * @param error   why there is no value, or {@code null}
     */
    record Entry(String name, S7Address address, Variable variable, Object value, String error) {

        /** What it is, for the comparison of two snapshots. */
        String what() {
            return address != null ? address.toString() : "\"" + variable.name();
        }

        /** How a person reads it. */
        String label() {
            return name != null ? name : address != null ? address.toString() : variable.name();
        }


        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            if (name != null) {
                m.put("name", name);
            }
            if (address != null) {
                m.put("address", address.toString());
                m.put("type", address.type().toString());
            } else {
                m.put("variable", variable.name());
                if (variable.type() != null) {
                    m.put("type", variable.type().toString());
                    m.put("count", variable.count());
                }
            }
            m.put(error == null ? "value" : "error", error == null ? value : error);
            return m;
        }

        /** The value for the memory of a CPU. */
        S7Value typed() {
            return address != null ? typed(address, value) : typed(variable, value);
        }

        static S7Value typed(Variable v, Object json) {
            List<?> all = json instanceof List<?> l ? l : List.of(json);
            return ValueText.parse(v.name(), v.type(), v.count(), all.stream().map(String::valueOf).toList());
        }

        static S7Value typed(S7Address address, Object json) {
            List<?> all = json instanceof List<?> l ? l : List.of(json);
            return ValueText.parse(address, all.stream().map(String::valueOf).toList());
        }
    }

    /** What to read: the names or the addresses that the caller gives. */
    static Map<S7Address, String> selection(Target target, List<String> given) {
        Map<S7Address, String> all = new LinkedHashMap<>();
        given.forEach(g -> all.put(target.address(g), Addresses.name(target, g)));
        return all;
    }

    /** The full data blocks of a CPU, as octets. */
    static Map<S7Address, String> dataBlocks(S7Client client) {
        Map<S7Address, String> all = new LinkedHashMap<>();
        for (BlockEntry b : CpuTarget.await(client.listBlocks(BlockType.DB))) {
            int octets = CpuTarget.await(client.blockInfo(BlockType.DB, b.number())).workMemory();
            if (octets > 0) {
                all.put(S7Address.octets(S7Area.DATA_BLOCK, b.number(), 0, octets), null);
            }
        }
        return all;
    }

    static Snapshot take(S7Client client, String host, Map<S7Address, String> addresses) {
        String time = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        CpuTarget.await(client.connect());
        Map<String, Object> identity;
        try {
            identity = identity(CpuTarget.await(client.identity()));
        } catch (S7ErrorException | S7ItemException | MalformedMessageException e) {
            identity = Map.of(); // An S7-1200 or S7-1500 refuses it.
        }
        List<S7Address> list = List.copyOf(addresses.keySet());
        List<Entry> values = new ArrayList<>();
        // Block by block: one large block must not reach the bound of an answer for the others.
        for (int i = 0; i < list.size(); i += 100) {
            for (ReadResult r : CpuTarget.readAll(client, list.subList(i, Math.min(i + 100, list.size())))) {
                values.add(new Entry(addresses.get(r.address()), r.address(), null,
                        r.isSuccess() ? ValueText.json(r.address(), r.value()) : null,
                        r.isSuccess() ? null : Addresses.error(r)));
            }
        }
        return new Snapshot(time, host, identity, values);
    }

    /** The identity and the values of variables, over S7comm-plus. A variable that the CPU does not have is an error. */
    static Snapshot take(S7PlusClient client, String host, Map<String, String> variables) {
        String time = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        Map<String, Object> identity;
        try {
            identity = identity(CpuTarget.await(client.identity()));
        } catch (S7ErrorException | S7PlusErrorException | S7ItemException | MalformedMessageException e) {
            identity = Map.of();
        }
        Map<String, Entry> values = new LinkedHashMap<>();
        List<String> known = new ArrayList<>();
        variables.forEach((variable, name) -> {
            values.put(variable, null); // Keeps the order.
            known.add(variable);
        });
        for (int i = 0; i < known.size(); i += 100) {
            for (SymbolResult r : CpuTarget.readNames(client, known.subList(i, Math.min(i + 100, known.size())))) {
                Optional<Symbol> s = unknown(r) ? Optional.empty() : symbol(client, r.name());
                if (s.isEmpty()) {
                    values.put(r.name(), new Entry(variables.get(r.name()), null, new Variable(r.name(), null, 0), null,
                            "the CPU has no such variable"));
                    continue;
                }
                values.put(r.name(), new Entry(variables.get(r.name()), null,
                        new Variable(s.get().name(), s.get().type(), s.get().count()),
                        r.isSuccess() ? ValueText.json(s.get().count(), r.value()) : null,
                        r.failure().map(e -> Text.oneLine(e.getMessage())).orElse(null)));
            }
        }
        return new Snapshot(time, host, identity, List.copyOf(values.values()));
    }

    private static boolean unknown(SymbolResult r) {
        return r.failure().filter(e -> e instanceof S7SymbolException && e.delivery() == Delivery.NOT_SENT).isPresent();
    }

    /** The variable of a name, or empty when the CPU has none. */
    static Optional<Symbol> symbol(S7PlusClient client, String name) {
        try {
            return Optional.of(CpuTarget.await(client.symbol(name)));
        } catch (S7SymbolException e) {
            return Optional.empty();
        }
    }

    static Map<String, Object> identity(CpuIdentity i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderNumber", i.orderNumber());
        m.put("firmware", i.firmware());
        m.put("stationName", i.stationName());
        m.put("moduleName", i.moduleName());
        m.put("moduleType", i.moduleType());
        m.put("serialNumber", i.serialNumber());
        return m;
    }

    int failed() {
        return (int) values.stream().filter(v -> v.error() != null).count();
    }

    Map<String, Object> json() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", SCHEMA);
        m.put("time", time);
        m.put("host", host);
        m.put("identity", identity);
        m.put("values", values.stream().map(Entry::json).toList());
        return m;
    }

    static Snapshot read(Path file) {
        String at = Text.oneLine(file.toString());
        try {
            Map<String, Object> m = JsonReader.readObject(SecureFiles.read(file, MAX_OCTETS), LIMITS);
            if (!SCHEMA.equals(m.get("schema"))) {
                throw new IllegalArgumentException("not a snapshot: the schema must be " + SCHEMA);
            }
            List<Entry> values = new ArrayList<>();
            if (!(m.get("values") instanceof List<?> list)) {
                throw new IllegalArgumentException("values must be a list");
            }
            for (Object o : list) {
                values.add(entry(o));
            }
            Map<String, Object> identity = new LinkedHashMap<>();
            if (m.get("identity") instanceof Map<?, ?> i) {
                i.forEach((k, v) -> identity.put(String.valueOf(k), v));
            }
            return new Snapshot(String.valueOf(m.get("time")), String.valueOf(m.get("host")), identity, values);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, at + " cannot be read: " + SecureFiles.reason(e));
        } catch (JsonException | IllegalArgumentException | CliException | S7Exception e) {
            throw new CliException(ExitCode.USAGE, at + ": " + Text.oneLine(e.getMessage()));
        }
    }

    private static Entry entry(Map<?, ?> m, String variable) {
        String name = m.get("name") instanceof String n ? n : null;
        S7Type type = m.get("type") instanceof String t ? S7Type.valueOf(t) : null;
        int count = m.get("count") instanceof Long c && c > 0 && c <= 1 << 20 ? c.intValue() : 0;
        Variable v = new Variable(variable, type, count);
        if (m.get("error") instanceof String error) {
            return new Entry(name, null, v, null, error);
        }
        if (type == null || count == 0 || m.get("value") == null) {
            throw new IllegalArgumentException(variable + " needs a type, a count and a value, or an error");
        }
        Entry e = new Entry(name, null, v, m.get("value"), null);
        e.typed();
        return e;
    }

    private static Entry entry(Object o) {
        if (o instanceof Map<?, ?> v && v.get("variable") instanceof String variable) {
            return entry(v, variable);
        }
        if (!(o instanceof Map<?, ?> m) || !(m.get("address") instanceof String text)) {
            throw new IllegalArgumentException("each value needs an address or a variable");
        }
        String name = m.get("name") instanceof String n ? n : null;
        S7Address address = S7Address.parse(text);
        if (m.get("error") instanceof String error) {
            return new Entry(name, address, null, null, error);
        }
        if (m.get("value") == null) {
            throw new IllegalArgumentException(address + " has no value and no error");
        }
        Entry e = new Entry(name, address, null, m.get("value"), null);
        e.typed(); // A value that does not go with the type stops here.
        return e;
    }
}
