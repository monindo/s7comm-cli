package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Confirmer;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Main;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.StopSignal;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.cli.ui.UiServer;
import com.monindo.protocol.s7comm.cli.ui.UiSession;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 ui}: a page for the work with CPUs. */
@Command(name = "ui", description = "Open a page for a browser of this computer: the CPUs, their values and blocks, snapshots, "
        + "checks, simulated CPUs, and changes with a confirmation. Other computers cannot connect. It runs until Ctrl+C.")
public final class UiCommand implements Callable<Integer> {

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
    private boolean help;

    @Option(names = "--site", paramLabel = "PROFILE", description = "The site profile. Also with S7_SITE in the "
            + "environment.")
    private String site;

    @Option(names = "--port", description = "The TCP port of the page, on 127.0.0.1. Default: a free one.",
            defaultValue = "0")
    private int port;

    @Option(names = "--read-only", description = "Refuse every change. Also with S7_READ_ONLY=true in the environment, and "
            + "with readOnly in the site profile.")
    private boolean readOnly;

    @Option(names = "--for", paramLabel = "DURATION", description = "Stop after this time. Default: ${DEFAULT-VALUE}.",
            defaultValue = "24h")
    private String duration;

    @Parameters(index = "0", arity = "0..1", paramLabel = "HOST", description = "A CPU to show at the start: its IP address, "
            + "its host name, or its name in the site profile.")
    private String host;

    @Option(names = "--cpu-port", paramLabel = "PORT", description = "The TCP port of HOST. Default: 102.")
    private Integer cpuPort;

    @Option(names = "--rack", description = "The rack of HOST. Default: 0.")
    private Integer rack;

    @Option(names = "--slot", description = "The slot of HOST. Default: 1.")
    private Integer slot;

    @Option(names = "--type", description = "The kind of connection of HOST: pg, op or basic. Default: pg.")
    private ConnectionType type;

    @Option(names = "--tsaps", paramLabel = "LOCAL,REMOTE", description = "The two TSAPs of HOST, for example 03.00,02.00.")
    private String tsaps;

    @Option(names = "--certificate", paramLabel = "SHA256", description = "The SHA-256 of the certificate of HOST. Without it, "
            + "the page shows the certificate and asks.")
    private String certificate;

    @Option(names = "--user", description = "The user, if HOST has user names. The password is in S7_PASSWORD in the "
            + "environment, never in the page.")
    private String user;

    @Option(names = "--weakest-security", paramLabel = "PROTECTION", description = "The weakest protection to accept for HOST: "
            + "tls, session-key or none. Default: tls. Everybody on the network can read a session without TLS.")
    private String weakest;

    @Option(names = "--public-key", paramLabel = "KEY", description = "The public key of HOST, if it has no TLS.")
    private String publicKey;

    @Option(names = "--ca", paramLabel = "FILE", description = "A PEM file with the certificate authority of the project. The "
            + "page can use it for each CPU, in place of a certificate.")
    private Path authority;

    @Option(names = "--timeout", paramLabel = "DURATION", description = "The time to wait for an answer of any CPU. Default: "
            + "3s, or 5s by name.")
    private String timeout;

    @Option(names = "--anomaly-reports", description = "Show a report, without values and addresses, when a CPU answers "
            + "against the protocol.")
    private boolean reports;

    @Option(names = "--audit-file", paramLabel = "FILE", description = "The audit trail. Also with S7_AUDIT_FILE in the "
            + "environment. Default: audit.jsonl in the state directory.")
    private Path auditFile;

    @Option(names = "--serve-config", paramLabel = "FILE", description = "A configuration of s7 serve that the page may run. Can "
            + "be repeated. The page runs no other one.")
    private List<Path> configs = new ArrayList<>();

    private final Console console;

    /** Makes the command. */
    public UiCommand(Console console) {
        this.console = console;
    }

    /** The settings of HOST, by the names of the arguments of the page. */
    private Map<String, Object> cpu() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cpu", host);
        m.put("port", cpuPort);
        m.put("rack", rack);
        m.put("slot", slot);
        m.put("type", type == null ? null : type.name().toLowerCase(Locale.ROOT));
        m.put("tsaps", tsaps);
        m.put("certificate", certificate);
        m.put("user", user);
        m.put("weakestSecurity", weakest);
        m.put("publicKey", publicKey);
        m.values().removeIf(Objects::isNull);
        if (host == null && !m.isEmpty()) {
            throw new CliException(ExitCode.USAGE, "the settings of a CPU, such as --slot or --certificate, need HOST");
        }
        if (cpuPort != null && (cpuPort < 1 || cpuPort > 0xFFFF)) {
            throw new CliException(ExitCode.USAGE, "--cpu-port must be 1 to 65535");
        }
        if (weakest != null) {
            try {
                PlusSession.security(weakest);
            } catch (IllegalArgumentException e) {
                throw new CliException(ExitCode.USAGE, "--weakest-security must be tls, session-key or none");
            }
        }
        return m;
    }

    private static void readable(String option, Path file) {
        if (!Files.isReadable(file)) {
            throw new CliException(ExitCode.USAGE, option + ": " + Text.oneLine(file.toString()) + " cannot be read");
        }
    }

    private UiSession session(Optional<SiteProfile> profile, Optional<String> lock) {
        if (timeout != null) {
            CpuOptions.timeout(timeout);
        }
        if (authority != null) {
            readable("--ca", authority);
        }
        configs.forEach(c -> readable("--serve-config", c));
        Set<String> certified = profile.map(p -> p.cpus().entrySet().stream().filter(e -> e.getValue().plus().certificate()
                .isPresent()).map(Map.Entry::getKey).collect(Collectors.toSet())).orElse(Set.of());
        return new UiSession(profile.map(SiteProfile::name).orElse(null), site, certified, lock.orElse(null), RootCommand.version(),
                console.env(PlusSession.PASSWORD).isPresent(), cpu(), Optional.ofNullable(authority), Optional.ofNullable(timeout),
                reports, configs, Dirs.of(console).state());
    }

    @Override
    public Integer call() throws InterruptedException {
        Duration length = WatchCommand.parse("--for", duration);
        if (port < 0 || port > 0xFFFF) {
            throw new CliException(ExitCode.USAGE, "--port must be 0 to 65535");
        }
        Optional<SiteProfile> profile = CpuOptions.profile(console, site);
        Optional<String> lock = SafetyGate.lock(console, readOnly, profile);
        Console sited = site == null ? console : console.with("S7_SITE", site);
        Console base = auditFile == null ? sited : sited.with("S7_AUDIT_FILE", auditFile.toString());
        UiServer.Runner runner = new UiServer.Runner() {

            @Override
            public int run(List<String> args, boolean change, Confirmer confirmer, StopSignal stop, PrintWriter out,
                    PrintWriter err) {
                return run(args, change, confirmer, stop, out, err, causes -> { });
            }

            @Override
            public int run(List<String> args, boolean change, Confirmer confirmer, StopSignal stop, PrintWriter out,
                    PrintWriter err, Consumer<List<String>> causes) {
                return Main.run(base.child(out, err, confirmer, Console.Via.UI,
                        change ? lock : Optional.of("this request only reads")).stoppedBy(stop), out, err,
                        cause -> causes.accept(Addresses.hints(cause)), args.toArray(String[]::new));
            }
        };
        UiSession session = session(profile, lock);
        try (UiServer server = UiServer.start(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), runner, session,
                Clock.systemUTC(), console.note())) {
            console.data().accept(server.url() + System.lineSeparator());
            console.note().accept("ui: open the address above in a browser of this computer. It holds the key of this "
                    + "session: do not share it. " + (lock.isEmpty() ? "Each change asks for your confirmation in the page."
                    : "Every change is refused, because " + lock.get() + ".") + " Ctrl+C stops.");
            // Ctrl+C lets a change that is being sent end, so that a confirmed change gets its result in the audit trail.
            Thread hook = new Thread(server::close, "s7-ui-stop");
            Runtime.getRuntime().addShutdownHook(hook);
            try {
                TimeUnit.MILLISECONDS.sleep(length.toMillis());
            } finally {
                Runtime.getRuntime().removeShutdownHook(hook);
            }
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "cannot listen on port " + port + ": " + Text.oneLine(e.getMessage()));
        }
        return ExitCode.SUCCESS.code();
    }
}
