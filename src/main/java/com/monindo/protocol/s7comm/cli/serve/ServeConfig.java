package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Fields;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.config.Networks;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.server.IpNetwork;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * The configuration of {@code s7 serve}.
 *
 * @param bind       the local address
 * @param allowFrom  the clients that may connect; empty for all
 * @param identity   what the CPU says about itself
 * @param writeFrom  the clients that may write; empty for none
 * @param stateDir   the directory of the kept values
 * @param dataBlocks the smallest sizes of data blocks
 * @param byName     whether the values are variables of S7comm-plus, not addresses of S7comm
 * @param weakest    the weakest protection of a session of S7comm-plus
 * @param values     the values
 */
public record ServeConfig(InetSocketAddress bind, List<IpNetwork> allowFrom, Optional<CpuIdentity> identity,
        List<IpNetwork> writeFrom, Optional<Path> stateDir, Map<Integer, Integer> dataBlocks, boolean byName,
        SessionSecurity weakest, List<Item> values) {

    /** The schema of the file. */
    public static final String SCHEMA = "s7comm-serve/1";

    /** Copies the lists. */
    public ServeConfig {
        allowFrom = List.copyOf(allowFrom);
        writeFrom = List.copyOf(writeFrom);
        dataBlocks = Map.copyOf(dataBlocks);
        values = List.copyOf(values);
    }

    /**
     * One value of the memory.
     *
     * @param name      its name in the output, the metrics and the standard input
     * @param place     its address or its variable
     * @param writable  whether a client of {@code writes.allowFrom} may write it
     * @param statusBit a bit, or a variable with the type BOOL, that says whether the source works
     * @param source    where the value comes from; empty for 0
     */
    public record Item(String name, Place place, boolean writable, Optional<Place> statusBit, Optional<Source> source) {
    }

    /** Where a value comes from. */
    public sealed interface Source {

        /** The time between two values; empty when nobody asks for them. */
        default Optional<Duration> every() {
            return Optional.empty();
        }

        /** A value that does not change. */
        record Fixed(List<String> words) implements Source {

            /** Copies the list. */
            public Fixed {
                words = List.copyOf(words);
            }
        }

        /** A text file, or a value of a JSON file. */
        record FileRead(Path file, Optional<String> pointer, Duration period) implements Source {
            @Override
            public Optional<Duration> every() {
                return Optional.of(period);
            }
        }

        /** The answer of a web server. */
        record Http(URI uri, Optional<String> pointer, Duration period, Duration timeout) implements Source {
            @Override
            public Optional<Duration> every() {
                return Optional.of(period);
            }
        }

        /** JSON lines on the standard input. */
        record Stdin() implements Source {
        }

        /** A calculated signal. */
        record Generated(Signal signal, double min, double max, int steps, Duration period) implements Source {
            @Override
            public Optional<Duration> every() {
                return Optional.of(period);
            }
        }
    }

    /** The form of a calculated signal. */
    public enum Signal {
        /** A sine wave. */
        SINE,
        /** From the smallest value to the largest one, then again. */
        RAMP,
        /** Any value of the range. */
        RANDOM,
        /** The smallest value, then the largest one. */
        TOGGLE
    }

    /**
     * Reads a file. Relative paths in it start at its directory.
     *
     * @throws CliException if the file is wrong
     */
    public static ServeConfig load(Path file) {
        String at = Text.oneLine(file.toString());
        try {
            return of(new Fields("", JsonReader.readObject(SecureFiles.read(file, Limits.MAX_CONFIG_BYTES))),
                    file.toAbsolutePath().resolveSibling("."));
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, at + " cannot be read: " + SecureFiles.reason(e));
        } catch (JsonException | IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, at + ": " + Text.oneLine(e.getMessage()));
        }
    }

    private static ServeConfig of(Fields f, Path dir) {
        f.schema(SCHEMA);
        Fields network = f.object("network").orElse(new Fields("network", Map.of()));
        InetSocketAddress bind = new InetSocketAddress(Networks.address(network.text("bind").orElse("127.0.0.1")),
                network.integer("port", 0, 0xFFFF).orElse(102));
        List<IpNetwork> allowFrom = Networks.networks(network.texts("allowFrom"));
        Optional<SessionSecurity> weakest = network.text("weakestSecurity").map(w -> security(network, w));
        network.end();
        Fields writes = f.object("writes").orElse(new Fields("writes", Map.of()));
        List<IpNetwork> writeFrom = Networks.networks(writes.texts("allowFrom"));
        writes.end();
        Map<Integer, Integer> blocks = new TreeMap<>();
        f.object("dataBlocks").ifPresent(b -> {
            for (String number : b.keys()) {
                if (!number.matches("[1-9][0-9]{0,4}") || Integer.parseInt(number) > 0xFFFF) {
                    throw new IllegalArgumentException("dataBlocks: a number is 1 to 65535: " + number);
                }
                blocks.put(Integer.parseInt(number), b.integer(number, 1, 0x10000).orElseThrow(
                        () -> new IllegalArgumentException("dataBlocks." + number + " must be an integer")));
            }
        });
        List<Item> items = new ArrayList<>();
        for (Fields i : f.objects("values")) {
            items.add(item(i, dir));
        }
        boolean byName = items.stream().anyMatch(i -> i.place() instanceof Place.Variable);
        if (byName && items.stream().anyMatch(i -> i.place() instanceof Place.Address)) {
            throw new IllegalArgumentException("one port serves one protocol: give every value an address, or every value a "
                    + "variable. For both, run two commands with two files");
        }
        if (byName && !blocks.isEmpty()) {
            throw new IllegalArgumentException("dataBlocks goes with addresses only");
        }
        if (!byName && weakest.isPresent()) {
            throw new IllegalArgumentException("network.weakestSecurity goes with variables only: S7comm has no protection");
        }
        Optional<CpuIdentity> identity = f.object("identity").map(i -> identity(i, byName));
        Optional<Path> state = f.text("stateDir").map(dir::resolve).map(Path::normalize);
        f.end();
        check(items);
        return new ServeConfig(bind, allowFrom, identity, writeFrom, state, blocks, byName,
                weakest.orElse(SessionSecurity.TLS), items);
    }

    private static SessionSecurity security(Fields f, String word) {
        return switch (word) {
            case "tls" -> SessionSecurity.TLS;
            case "session-key" -> SessionSecurity.SESSION_KEY;
            case "none" -> SessionSecurity.NONE;
            default -> throw f.error("weakestSecurity must be tls, session-key or none");
        };
    }

    private static CpuIdentity identity(Fields f, boolean byName) {
        // Clients choose the form of the password from the order number and the firmware.
        CpuIdentity usual = byName ? NamedCpu.IDENTITY : new CpuIdentity("", "0.0.0", "", "", "", "", "");
        CpuIdentity i = new CpuIdentity(f.text("orderNumber").orElse(usual.orderNumber()),
                f.text("firmware").orElse(usual.firmware()),
                f.text("stationName").orElse(""), f.text("moduleName").orElse("s7-serve"),
                f.text("moduleType").orElse("s7-serve"), "", f.text("serialNumber").orElse(""));
        f.end();
        return i;
    }

    private static Item item(Fields f, Path dir) {
        String name = SiteProfile.name(f.path(), f.need("name"));
        Place place = place(f);
        boolean byName = place instanceof Place.Variable;
        Optional<Place> status = byName ? f.text("statusBit").map(t -> variable(f, t, "BOOL"))
                : address(f, "statusBit").map(Place.Address::new);
        if (status.filter(p -> p.type() != S7Type.BOOL || p.count() != 1).isPresent()) {
            throw f.error("statusBit must be one bit, for example DB1.DBX0.0");
        }
        boolean writable = f.flag("writable", false);
        Optional<Source> source = f.object("source").map(s -> source(s, dir));
        f.end();
        if (writable && source.filter(s -> !(s instanceof Source.Fixed)).isPresent()) {
            throw f.error("a writable value has a fixed source, or none: another one would replace what a client wrote");
        }
        if (source.isPresent() && source.get() instanceof Source.Generated && !Signals.fits(place.type())) {
            throw f.error("a generator needs a number or a BOOL");
        }
        return new Item(name, place, writable, status, source);
    }

    private static Place place(Fields f) {
        Optional<S7Address> address = address(f, "address");
        Optional<String> name = f.text("variable");
        if (address.isPresent() == name.isPresent()) {
            throw f.error("a value needs an address, or a variable and its type");
        }
        return address.<Place>map(Place.Address::new).orElseGet(() -> variable(f, name.get(), f.need("type")));
    }

    private static Place.Variable variable(Fields f, String name, String type) {
        try {
            return Place.Variable.of(name, type);
        } catch (IllegalArgumentException e) {
            throw f.error(e.getMessage());
        }
    }

    private static Optional<S7Address> address(Fields f, String key) {
        return f.text(key).map(t -> {
            try {
                return S7Address.parse(t);
            } catch (IllegalArgumentException e) {
                throw f.error(key + ": " + e.getMessage() + ": " + t);
            }
        });
    }

    private static Source source(Fields f, Path dir) {
        Source s;
        if (f.has("fixed")) {
            s = new Source.Fixed(f.words("fixed").orElseThrow());
        } else if (f.has("file")) {
            s = new Source.FileRead(dir.resolve(f.need("file")).normalize(), pointer(f), period(f));
        } else if (f.has("http")) {
            s = new Source.Http(uri(f), pointer(f), period(f), f.duration("timeout", Duration.ofMillis(1),
                    Limits.SOURCE_TIMEOUT).orElse(Duration.ofSeconds(5)));
        } else if (f.has("stdin")) {
            if (!f.flag("stdin", false)) {
                throw f.error("stdin must be true");
            }
            s = new Source.Stdin();
        } else if (f.has("generator")) {
            s = generated(f);
        } else {
            throw f.error("a source has one of fixed, file, http, stdin or generator");
        }
        f.end();
        return s;
    }

    private static Source generated(Fields f) {
        Signal signal;
        String word = f.need("generator");
        try {
            signal = Signal.valueOf(word.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw f.error("generator must be sine, ramp, random or toggle");
        }
        double min = f.number("min").orElse(0.0);
        double max = f.number("max").orElse(1.0);
        if (!(min <= max)) {
            throw f.error("min must not be larger than max");
        }
        return new Source.Generated(signal, min, max, f.integer("steps", 2, 1_000_000).orElse(60), period(f));
    }

    private static URI uri(Fields f) {
        String text = f.need("http");
        try {
            URI uri = URI.create(text);
            if (("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null
                    && uri.getUserInfo() == null) {
                return uri;
            }
        } catch (IllegalArgumentException e) {
            throw f.error("not a URL");
        }
        throw f.error("http needs an http or https URL without a user name");
    }

    private static Duration period(Fields f) {
        return f.duration("every", Limits.SOURCE_PERIOD, Duration.ofDays(1)).orElse(Duration.ofSeconds(10));
    }

    private static Optional<String> pointer(Fields f) {
        Optional<String> p = f.text("pointer");
        if (p.isPresent() && !JsonPointer.valid(p.get())) {
            throw f.error("pointer must be a JSON pointer, for example /data/value");
        }
        return p;
    }

    /** Two values in the same octets would write over each other, and could open an address to writes. */
    private static void check(List<Item> items) {
        if (items.isEmpty() || items.size() > Limits.SERVE_VALUES) {
            throw new IllegalArgumentException("values must hold 1 to " + Limits.SERVE_VALUES + " values");
        }
        List<Span> spans = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (Item i : items) {
            if (!names.add(i.name())) {
                throw new IllegalArgumentException("two values have the name " + i.name());
            }
            for (Place p : i.statusBit().map(s -> List.of(i.place(), s)).orElse(List.of(i.place()))) {
                if (p instanceof Place.Address a) { // The memory of variables finds two of the same name.
                    Span s = Span.of(a.address());
                    if (spans.stream().anyMatch(s::overlaps)) {
                        throw new IllegalArgumentException(i.name() + ": another value uses a part of its address");
                    }
                    spans.add(s);
                }
            }
        }
    }
}
