package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.HangUp;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.Networks;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.http.MetricsEndpoint;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.cli.serve.ConfigWatch;
import com.monindo.protocol.s7comm.cli.serve.KeptCertificate;
import com.monindo.protocol.s7comm.cli.serve.Serve;
import com.monindo.protocol.s7comm.cli.serve.ServeConfig;
import com.monindo.protocol.s7comm.cli.serve.StdinLines;
import com.monindo.protocol.s7comm.server.IpNetwork;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 serve}: a simulated CPU whose values come from files, web servers, the standard input or generators. */
@Command(name = "serve", description = "Be a CPU with the values of a configuration file: from files, HTTP, the standard "
        + "input or generators. Values with an address speak S7comm, values with a variable speak S7comm-plus. It prints each accepted write as a JSON line.")
public final class ServeCommand extends BaseCommand {

    @Parameters(index = "0", paramLabel = "FILE", description = "The configuration, JSON.")
    private Path file;

    @Option(names = "--check", description = "Check the file, ask each source once, and stop. It opens no port.")
    private boolean check;

    @Option(names = "--watch-config", description = "Load the file again when it changes. SIGHUP does it too.")
    private boolean watch;

    @Option(names = "--read-only", description = "Refuse every write. Also with S7_READ_ONLY=true in the environment.")
    private boolean readOnly;

    @Option(names = "--audit-file", paramLabel = "FILE", description = "The file for the accepted writes, JSON lines. Default: "
            + "serve.jsonl in the state directory.")
    private Path auditFile;

    @Option(names = "--metrics", paramLabel = "ADDRESS:PORT", description = "Give metrics over HTTP on this address, for "
            + "example 127.0.0.1:9464. They have no authentication.")
    private String metrics;

    @Option(names = "--metrics-allow-from", paramLabel = "ADDRESS", description = "A client or a network, for example "
            + "192.0.2.0/24, that may read the metrics. Necessary when --metrics is not a loopback address.")
    private List<String> metricsFrom = List.of();

    @Option(names = "--for", paramLabel = "DURATION", description = "Stop after this time. Default: never.")
    private String duration;

    private final KeptCertificate certificate = new KeptCertificate();
    private volatile Serve running;
    private StdinLines input;

    /** Makes the command. */
    public ServeCommand(Console console) {
        super(console);
    }

    private static CliException usage(String message) {
        return new CliException(ExitCode.USAGE, message);
    }

    @Override
    public Integer call() {
        ServeConfig config = ServeConfig.load(file);
        if (check) {
            return check(config);
        }
        Optional<Duration> length = Optional.ofNullable(duration).map(d -> WatchCommand.parse("--for", d));
        List<IpNetwork> readers = Networks.networks(metricsFrom);
        Optional<InetSocketAddress> metricsAt = Optional.ofNullable(metrics).map(Networks::socket);
        if (metricsAt.isEmpty() && !readers.isEmpty()) {
            throw usage("--metrics-allow-from goes with --metrics");
        }
        if (readers.isEmpty() && metricsAt.filter(a -> !a.getAddress().isLoopbackAddress()).isPresent()) {
            throw usage("--metrics on an address that is not loopback needs --metrics-allow-from, because the metrics have no "
                    + "authentication");
        }
        input = new StdinLines(console().in().get());
        run(config, length, metricsAt, readers);
        return ExitCode.SUCCESS.code();
    }

    private Integer check(ServeConfig config) {
        try (Serve serve = serve(config)) {
            List<String> failed = serve.check();
            Map<String, Object> d = document("serve-check");
            d.put("values", config.values().size());
            d.put("writes", serve.writes());
            d.put("failedSources", failed);
            emit(new Table("VALUES", "WRITES", "FAILED SOURCES").row(config.values().size(), serve.writes(),
                    String.join(" ", failed)), d);
            return (failed.isEmpty() ? ExitCode.SUCCESS : ExitCode.PARTIAL).code();
        }
    }

    private void run(ServeConfig first, Optional<Duration> length, Optional<InetSocketAddress> metricsAt,
            List<IpNetwork> readers) {
        Semaphore reload = new Semaphore(0);
        ServeConfig config = first;
        running = started(config);
        MetricsEndpoint endpoint = null;
        ConfigWatch watcher = null;
        try {
            if (metricsAt.isPresent()) {
                endpoint = MetricsEndpoint.start(metricsAt.get(), readers, () -> running.metrics());
                console().note().accept("metrics on http://" + metrics + "/metrics");
            }
            if (console().via() == Console.Via.CLI) {
                HangUp.handle(reload::release); // The signal belongs to the process, not to an operation of a page.
            }
            if (watch) {
                watcher = ConfigWatch.start(file, reload::release);
            }
            long begin = System.nanoTime();
            long most = length.map(Duration::toNanos).orElse(Long.MAX_VALUE);
            for (long left = most; left > 0; left = most - (System.nanoTime() - begin)) {
                if (reload.tryAcquire(left, TimeUnit.NANOSECONDS)) {
                    reload.drainPermits();
                    config = reloaded(config);
                }
            }
        } catch (IOException e) {
            throw usage("cannot give metrics on " + Text.oneLine(metrics) + ": " + Text.oneLine(e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (watcher != null) {
                watcher.close();
            }
            if (endpoint != null) {
                endpoint.close();
            }
            running.close();
        }
    }

    /** Starts the new configuration. After a mistake, the old one stays. Clients connect again. */
    private ServeConfig reloaded(ServeConfig old) {
        ServeConfig next;
        try {
            next = ServeConfig.load(file);
            serve(next).close(); // The fixed values and the size of the memory.
        } catch (CliException e) {
            console().note().accept("s7: not loaded, the old configuration stays: " + e.getMessage());
            return old;
        }
        running.close();
        try {
            running = started(next);
            return next;
        } catch (CliException | IllegalArgumentException e) {
            console().note().accept("s7: not loaded, the old configuration stays: " + Text.oneLine(e.getMessage()));
            running = started(old);
            return old;
        }
    }

    private Serve serve(ServeConfig config) {
        Path audit = auditFile != null ? auditFile : Dirs.of(console()).state().resolve("serve.jsonl");
        return new Serve(config, SafetyGate.lock(console(), readOnly, Optional.empty()).isPresent(), new Serve.Login(
                console().env(PlusSession.PASSWORD), certificate), new Serve.Sinks(
                console().note(), e -> SimCommand.event(console(), e), line -> {
                    Map<String, Object> all = AuditTrail.line(console(), "serve");
                    all.putAll(line);
                    AuditTrail.append(audit, all);
                }, write -> {
                    Map<String, Object> d = new LinkedHashMap<>(document("serve-write"));
                    d.put("time", Instant.now().toString());
                    d.putAll(write);
                    console().data().accept(Json.write(d, false) + "\n");
                }));
    }

    private Serve started(ServeConfig config) {
        Serve serve = serve(config);
        boolean ok = false;
        try {
            serve.start(input);
            ok = true;
        } catch (IOException e) {
            throw SimCommand.cannotListen(config.bind(), e);
        } finally {
            if (!ok) {
                serve.close();
            }
        }
        console().note().accept("serving " + config.values().size() + " value(s) on " + serve.address().getAddress()
                .getHostAddress() + ":" + serve.address().getPort() + "; " + (serve.writes() ? "writes from "
                + config.writeFrom().size() + " network(s)" : "every write is refused") + "; Ctrl+C stops");
        serve.notes().forEach(console().note());
        return serve;
    }
}
