package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.ReturnCode;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.config.Fields;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.http.HttpFetch;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.diagnostics.DiagnosticEvent;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;

/**
 * One simulated CPU of {@code s7 serve}: a memory with the values of a configuration, and the sources that change them. A
 * client may write a value when the configuration lists the value and the client. A reload closes it and makes another one.
 * Thread-safe.
 */
public final class Serve implements AutoCloseable {

    private static final JsonReader.Limits STATE = new JsonReader.Limits(64 << 20, 8, 20_000_000, 1 << 20);
    private static final String STATE_SCHEMA = "s7comm-cli/serve-state/1";

    /**
     * Where the messages of a run go.
     *
     * @param note   takes a line for a person
     * @param events takes the events of the server
     * @param audit  takes a write before the server stores it; a failure refuses the write
     * @param writes takes a write after the server stored it
     */
    public record Sinks(Consumer<String> note, Consumer<DiagnosticEvent> events, Audit audit,
            Consumer<Map<String, Object>> writes) {
    }

    /**
     * What a client of a CPU with names must know.
     *
     * @param password    the password, or empty for none
     * @param certificate the certificate of this run
     */
    public record Login(Optional<String> password, KeptCertificate certificate) {
    }

    /** The file of the accepted writes. */
    @FunctionalInterface
    public interface Audit {

        /** Takes a line. */
        void accept(Map<String, Object> line) throws IOException;
    }

    private final ServeConfig config;
    private final boolean writes;
    private final Sinks sinks;
    private final Cpu cpu;
    private final Map<String, Boolean> up = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> failures = new ConcurrentHashMap<>();
    private final AtomicLong accepted = new AtomicLong();
    private final AtomicLong refused = new AtomicLong();
    private final AtomicBoolean saving = new AtomicBoolean();
    private final List<Thread> threads = new ArrayList<>();
    private final HttpFetch http = new HttpFetch(Duration.ofSeconds(5));
    private List<String> notes = List.of();
    private StdinLines input;
    private volatile boolean started;
    private volatile boolean closed;
    /** The file of the kept values belongs to the next CPU of the run. Guarded by this. */
    private boolean released;

    /**
     * A CPU that does not listen yet.
     *
     * @param config   the configuration
     * @param readOnly whether every write is refused
     * @param login    the password and the certificate of a CPU with names
     * @param sinks    where messages go
     * @throws CliException if a fixed value does not go with its address
     */
    public Serve(ServeConfig config, boolean readOnly, Login login, Sinks sinks) {
        this.config = config;
        this.sinks = sinks;
        this.writes = !readOnly && !config.writeFrom().isEmpty()
                && config.values().stream().anyMatch(ServeConfig.Item::writable);
        this.cpu = config.byName() ? new NamedCpu(config, writes, login.password(), login.certificate())
                : new AddressCpu(config, writes);
        for (ServeConfig.Item i : config.values()) {
            if (i.source().orElse(null) instanceof ServeConfig.Source.Fixed && !sample(i, 0, null)) {
                throw new CliException(ExitCode.USAGE, i.name() + ": the fixed value does not go with " + i.place());
            }
        }
    }

    /**
     * Takes the kept values, listens, and starts the sources.
     *
     * @param stdin the standard input; the CPUs of one run share it
     * @throws IOException if the address cannot be used
     */
    public void start(StdinLines stdin) throws IOException {
        restore();
        notes = cpu.start(gate, sinks.events());
        started = true;
        boolean lines = false;
        for (ServeConfig.Item i : config.values()) {
            lines |= i.source().orElse(null) instanceof ServeConfig.Source.Stdin;
            i.source().flatMap(ServeConfig.Source::every).ifPresent(period -> threads.add(Thread.ofVirtual()
                    .name("s7-serve-source").start(() -> poll(i, period))));
        }
        if (lines) {
            input = stdin;
            stdin.attach(this);
        }
    }

    /** The address that the server listens on. */
    public InetSocketAddress address() {
        return cpu.address();
    }

    /** Lines for a person: the fingerprint of the certificate. */
    public List<String> notes() {
        return List.copyOf(notes);
    }

    /** Whether some client may write. */
    public boolean writes() {
        return writes;
    }

    /** Stops the server and the sources, and keeps the last values. */
    @Override
    public void close() {
        closed = true;
        if (input != null) {
            input.detach(this);
        }
        threads.forEach(Thread::interrupt);
        cpu.close();
        if (started) {
            synchronized (this) {
                if (accepted.get() > 0) {
                    save();
                }
                released = true;
            }
        }
        for (Thread t : threads) {
            try {
                t.join(1_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---- sources

    private void poll(ServeConfig.Item item, Duration period) {
        RandomGenerator random = new SplittableRandom(item.name().hashCode());
        for (long n = 0; !closed; n++) {
            sample(item, n, random);
            try {
                TimeUnit.NANOSECONDS.sleep(period.toNanos());
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Asks each source once, for {@code --check}. Returns the names of those that failed. */
    public List<String> check() {
        List<String> failed = new ArrayList<>();
        for (ServeConfig.Item i : config.values()) {
            if (i.source().flatMap(ServeConfig.Source::every).isPresent() && !sample(i, 0, new SplittableRandom(0))) {
                failed.add(i.name());
            }
        }
        return failed;
    }

    /** Takes one value of a source. After a failure, the last value stays. */
    private boolean sample(ServeConfig.Item item, long n, RandomGenerator random) {
        try {
            List<String> words = switch (item.source().orElseThrow()) {
                case ServeConfig.Source.Fixed s -> s.words();
                case ServeConfig.Source.FileRead f -> words(item, SecureFiles.read(f.file(), Limits.MAX_SOURCE_BYTES),
                        f.pointer());
                case ServeConfig.Source.Http h -> words(item, get(h), h.pointer());
                case ServeConfig.Source.Generated g -> Collections.nCopies(item.place().count(), Signals.word(g,
                        item.place().type(), n, random));
                case ServeConfig.Source.Stdin s -> throw new IllegalStateException("nobody asks the standard input");
            };
            store(item, words);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            status(item, false, SecureFiles.reason(e));
        } catch (CliException | S7Exception | IllegalArgumentException e) {
            status(item, false, e.getMessage());
        }
        return false;
    }

    private void store(ServeConfig.Item item, List<String> words) {
        cpu.set(item.place(), ValueText.parse(item.place().toString(), item.place().type(), item.place().count(), words));
        status(item, true, "");
    }

    private String get(ServeConfig.Source.Http h) throws IOException, InterruptedException {
        HttpFetch.Answer a = http.get(h.uri(), h.timeout(), Limits.MAX_SOURCE_BYTES);
        if (!a.ok()) {
            throw new IOException(a.timedOut() ? "no answer in time" : a.overLimit() ? "the answer is too large"
                    : a.status() < 0 ? a.failure() : "HTTP status " + a.status());
        }
        return a.text();
    }

    /** The words of a text, or of a value in a JSON text. A text of one element stays whole. */
    private static List<String> words(ServeConfig.Item item, String text, Optional<String> pointer) throws IOException {
        if (pointer.isEmpty()) {
            String t = text.strip();
            return item.place().count() == 1 ? List.of(t) : List.of(t.split("[\\s,;]+"));
        }
        try {
            return Fields.words(JsonPointer.get(JsonReader.read(text), pointer.get())
                    .orElseThrow(() -> new IOException("nothing at the JSON pointer " + pointer.get())));
        } catch (JsonException e) {
            throw new IOException("not JSON", e);
        }
    }

    private void status(ServeConfig.Item item, boolean ok, String why) {
        if (!ok) {
            failures.computeIfAbsent(item.name(), k -> new AtomicLong()).incrementAndGet();
        }
        Boolean before = up.put(item.name(), ok);
        item.statusBit().ifPresent(p -> cpu.set(p, S7Value.bool(ok)));
        // One line for each change of the state, not for each period.
        if (!ok && !Boolean.FALSE.equals(before)) {
            sinks.note().accept(Text.oneLine(item.name() + ": the source failed: " + why));
        } else if (ok && Boolean.FALSE.equals(before)) {
            sinks.note().accept(Text.oneLine(item.name() + ": the source works again"));
        }
    }

    /** Nobody can read the standard input any more. */
    void inputFailed(IOException e) {
        sinks.note().accept("standard input: " + SecureFiles.reason(e));
    }

    /** One line of the standard input: {@code {"name": "level", "value": 1}}. */
    void accept(String line) {
        if (line.isBlank()) {
            return;
        }
        try {
            if (line.length() > Limits.MAX_SOURCE_BYTES) {
                throw new IllegalArgumentException("the line is too long");
            }
            Fields f = new Fields("", JsonReader.readObject(line));
            String name = f.need("name");
            List<String> words = f.words("value").orElseThrow(() -> new IllegalArgumentException("value is missing"));
            f.end();
            ServeConfig.Item item = config.values().stream().filter(i -> i.name().equals(name)
                    && i.source().orElse(null) instanceof ServeConfig.Source.Stdin).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("no stdin source has the name " + name));
            store(item, words);
        } catch (JsonException | CliException | S7Exception | IllegalArgumentException e) {
            sinks.note().accept(Text.oneLine("standard input: " + e.getMessage()));
        }
    }

    // ---- writes

    private final Cpu.Gate gate = new Cpu.Gate() {

        @Override
        public ReturnCode decide(InetSocketAddress client, String what, Optional<String> why, List<ServeConfig.Item> touched,
                Map<String, Object> more) {
            String host = client.getAddress().getHostAddress();
            String reason = config.writeFrom().stream().noneMatch(n -> n.contains(client.getAddress()))
                    ? "writes.allowFrom does not list the client" : why.orElse(null);
            ReturnCode code = ReturnCode.ACCESS_DENIED;
            if (reason == null) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("client", host);
                line.put("names", touched.stream().map(ServeConfig.Item::name).toList());
                line.putAll(more);
                try {
                    sinks.audit().accept(line);
                    accepted.incrementAndGet();
                    return ReturnCode.SUCCESS;
                } catch (IOException e) {
                    reason = "the audit file cannot be written: " + SecureFiles.reason(e);
                    code = ReturnCode.HARDWARE_FAULT;
                }
            }
            refused.incrementAndGet();
            sinks.note().accept(Text.oneLine("refused the write of " + what + " from " + host + ": " + reason));
            return code;
        }

        @Override
        public void stored(InetSocketAddress client, ServeConfig.Item item, Map<String, Object> more) {
            // A client writes an array element by element: many writes, one file.
            if (config.stateDir().isPresent() && saving.compareAndSet(false, true)) {
                Thread.ofVirtual().name("s7-serve-save").start(() -> {
                    saving.set(false);
                    save();
                });
            }
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("client", client.getAddress().getHostAddress());
            line.put("name", item.name());
            line.putAll(more);
            sinks.writes().accept(line);
        }
    };

    // ---- kept values

    private Path stateFile() {
        return config.stateDir().orElseThrow().resolve("values.json");
    }

    private synchronized void save() {
        if (released || config.stateDir().isEmpty()) {
            return;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (ServeConfig.Item i : config.values()) {
            if (i.writable()) {
                Place p = cpu.kept(i.place());
                values.put(i.name(), Map.of("address", p.toString(), "value", ValueText.json(p.count(), cpu.get(p))));
            }
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("schema", STATE_SCHEMA);
        d.put("values", values);
        try {
            SecureFiles.write(stateFile(), Json.write(d, true) + "\n");
        } catch (IOException e) {
            sinks.note().accept("the kept values cannot be written: " + SecureFiles.reason(e));
        }
    }

    private void restore() {
        if (config.stateDir().isEmpty() || !Files.exists(stateFile())) {
            return;
        }
        try {
            Fields f = new Fields("", JsonReader.readObject(SecureFiles.read(stateFile(), STATE.maxChars()), STATE));
            f.schema(STATE_SCHEMA);
            Fields kept = f.object("values").orElseThrow(() -> new IllegalArgumentException("values is missing"));
            // Every value is read before one is used: a damaged file changes nothing.
            Map<Place, S7Value> all = new LinkedHashMap<>();
            for (ServeConfig.Item i : config.values()) {
                Optional<Fields> v = i.writable() ? kept.object(i.name()) : Optional.empty();
                if (v.isPresent() && v.get().need("address").equals(cpu.kept(i.place()).toString())) {
                    Place p = cpu.kept(i.place());
                    all.put(p, ValueText.parse(i.name(), p.type(), p.count(), v.get().words("value").orElse(List.of())));
                }
            }
            all.forEach(cpu::set);
        } catch (IOException | JsonException | CliException | S7Exception | IllegalArgumentException e) {
            sinks.note().accept(Text.oneLine("the kept values cannot be read, the values of the configuration are used: "
                    + e.getMessage()));
        }
    }

    /** The counters in the text format of Prometheus. */
    public String metrics() {
        StringBuilder sb = new StringBuilder("# TYPE s7_serve_writes_total counter\n");
        sb.append("s7_serve_writes_total{result=\"accepted\"} ").append(accepted.get()).append('\n');
        sb.append("s7_serve_writes_total{result=\"refused\"} ").append(refused.get()).append('\n');
        sb.append("# TYPE s7_serve_source_up gauge\n");
        // The names have letters, digits, - and _ only: nothing needs an escape.
        new TreeMap<>(up).forEach((name, ok) -> sb.append("s7_serve_source_up{name=\"").append(name).append("\"} ")
                .append(ok ? 1 : 0).append('\n'));
        sb.append("# TYPE s7_serve_source_failures_total counter\n");
        new TreeMap<>(failures).forEach((name, n) -> sb.append("s7_serve_source_failures_total{name=\"").append(name)
                .append("\"} ").append(n.get()).append('\n'));
        sb.append("# TYPE s7_serve_events_total counter\n");
        cpu.statistics().counts().forEach((type, n) -> sb.append("s7_serve_events_total{type=\"").append(type)
                .append("\"} ").append(n).append('\n'));
        return sb.toString();
    }
}
