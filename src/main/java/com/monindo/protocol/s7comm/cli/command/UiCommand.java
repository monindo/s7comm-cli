package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Confirmer;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Main;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.StopSignal;
import com.monindo.protocol.s7comm.cli.config.DefaultSite;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.cli.ui.OpenSite;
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
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 ui}: a page for the work with CPUs. */
@Command(name = "ui", description = "Open a page for a browser of this computer: the CPUs, their values and blocks, snapshots, "
        + "checks, simulated CPUs, and changes with a confirmation. Other computers cannot connect. It runs until Ctrl+C, or Quit in the page.")
public final class UiCommand implements Callable<Integer> {

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
    private boolean help;

    @Option(names = "--site", paramLabel = "PROFILE", description = "The site profile. Also with S7_SITE in the "
            + "environment. Default: that of s7 site use. Without one, the page asks for the site.")
    private String site;

    @Option(names = "--port", description = "The TCP port of the page, on 127.0.0.1. Default: a free one.",
            defaultValue = "0")
    private int port;

    @Option(names = "--listen", paramLabel = "ADDRESS:PORT", description = "The address and the TCP port of the page, in place of "
            + "--port. Only an address of this computer: 127.0.0.1, [::1] or localhost.")
    private String listen;

    @Option(names = "--idle", paramLabel = "DURATION", description = "Also stop when no page is open for this time, 1m or more. It "
            + "never stops while a task or a simulated CPU runs.")
    private String idle;

    @Option(names = "--open", description = "Also open the page in the default browser of this computer.")
    private boolean open;

    @Option(names = "--read-only", description = "Refuse every change. Also with S7_READ_ONLY=true in the environment, and "
            + "with readOnly in the site profile.")
    private boolean readOnly;

    @Option(names = {"--for", "--duration"}, paramLabel = "DURATION", description = "Stop after this time. Default: "
            + "${DEFAULT-VALUE}.",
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

    private static final Pattern LISTEN = Pattern.compile("\\[?(127\\.[0-9.]{5,11}|::1|localhost)]?:([0-9]{1,5})");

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

    /** Opens the sites, each with the lock of the start and its own one. */
    private final class Profiles implements OpenSite.Sites {

        @Override
        public OpenSite open(String name) {
            Optional<SiteProfile> p = Optional.ofNullable(name).map(n -> SiteProfile.load(Dirs.of(console), n));
            return p.map(x -> OpenSite.of(x, name, SafetyGate.lock(console, readOnly, p).orElse(null)))
                    .orElseGet(() -> OpenSite.none(true, SafetyGate.lock(console, readOnly, p).orElse(null)));
        }

        @Override
        public List<String> names() {
            try {
                return SiteProfile.names(Dirs.of(console));
            } catch (IOException e) {
                console.note().accept("ui: the site profiles cannot be listed: " + SecureFiles.reason(e));
                return List.of();
            }
        }
    }

    /** The site of the start: the option, S7_SITE, then the default site. Without one, HOST needs no site, else the page asks. */
    private OpenSite first(OpenSite.Sites sites) {
        Optional<String> name = Optional.ofNullable(site).or(() -> console.env("S7_SITE"));
        OpenSite first = null;
        if (name.isPresent()) {
            first = sites.open(name.get());
        } else {
            try {
                first = DefaultSite.read(Dirs.of(console)).map(sites::open).orElse(null);
            } catch (CliException e) {
                console.note().accept("ui: the default site is not open: " + e.getMessage());
            }
        }
        if (first == null) {
            first = OpenSite.none(host != null, SafetyGate.lock(console, readOnly, Optional.empty()).orElse(null));
        }
        return first.with(Optional.ofNullable(timeout), reports, "start");
    }

    private UiSession session() {
        if (timeout != null) {
            CpuOptions.timeout(timeout);
        }
        if (authority != null) {
            readable("--ca", authority);
        }
        configs.forEach(c -> readable("--serve-config", c));
        OpenSite.Sites sites = new Profiles();
        return new UiSession(first(sites), sites, RootCommand.version(), console.env(PlusSession.PASSWORD).isPresent(), cpu(),
                Optional.ofNullable(authority), configs, Dirs.of(console).state());
    }

    /** The address of the page: always one of this computer, and never a name that a server on the network translates. */
    private InetSocketAddress address() throws IOException {
        if (port < 0 || port > 0xFFFF) {
            throw new CliException(ExitCode.USAGE, "--port must be 0 to 65535");
        }
        if (listen == null) {
            return new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
        }
        if (port != 0) {
            throw new CliException(ExitCode.USAGE, "give --listen or --port, not both");
        }
        Matcher m = LISTEN.matcher(listen);
        if (!m.matches() || Integer.parseInt(m.group(2)) > 0xFFFF) {
            throw new CliException(ExitCode.USAGE, "--listen needs an address of this computer and a port, for example "
                    + "127.0.0.1:8080. The page has no protection for a network");
        }
        String name = m.group(1);
        return new InetSocketAddress(name.equals("localhost") ? InetAddress.getLoopbackAddress() : InetAddress.getByName(name),
                Integer.parseInt(m.group(2)));
    }

    private void open(UiServer server) {
        String why = "";
        try {
            if (console.browser().test(server.opener())) {
                return;
            }
        } catch (IOException e) {
            why = " (" + SecureFiles.reason(e) + ")";
        }
        console.note().accept("ui: the browser cannot be started" + why + ". Open the address yourself.");
    }

    @Override
    public Integer call() throws InterruptedException {
        Duration length = WatchCommand.parse("--for", duration);
        Optional<Duration> quiet = Optional.ofNullable(idle).map(t -> WatchCommand.parse("--idle", t));
        if (quiet.filter(d -> d.compareTo(Duration.ofMinutes(1)) < 0).isPresent()) {
            throw new CliException(ExitCode.USAGE, "--idle must be 1m or more");
        }
        UiSession session = session();
        Optional<String> lock = Optional.ofNullable(session.site().readOnly());
        Console base = auditFile == null ? console : console.with("S7_AUDIT_FILE", auditFile.toString());
        UiServer.Runner runner = new UiServer.Runner() {

            @Override
            public int run(List<String> args, boolean change, Confirmer confirmer, StopSignal stop, PrintWriter out,
                    PrintWriter err) {
                return run(session.site(), args, change, confirmer, stop, out, err, causes -> { });
            }

            @Override
            public int run(OpenSite open, List<String> args, boolean change, Confirmer confirmer, StopSignal stop, PrintWriter out,
                    PrintWriter err, Consumer<List<String>> causes) {
                return Main.run(base.with("S7_SITE", open.profile()).child(out, err, confirmer, Console.Via.UI,
                        change ? Optional.ofNullable(open.readOnly()) : Optional.of("this request only reads")).stoppedBy(stop), out,
                        err, cause -> causes.accept(Addresses.hints(cause)), args.toArray(String[]::new));
            }
        };
        try (UiServer server = UiServer.start(address(), runner, session, Clock.systemUTC(), console.note())) {
            console.data().accept(server.url() + System.lineSeparator());
            console.note().accept("ui: open the address above in a browser of this computer. It holds the key of this "
                    + "session: do not share it. " + (lock.isEmpty() ? "Each change asks for your confirmation in the page."
                    : "Every change is refused, because " + lock.get() + ".") + " Ctrl+C stops.");
            // Ctrl+C lets a change that is being sent end, so that a confirmed change gets its result in the audit trail.
            Thread hook = new Thread(server::close, "s7-ui-stop");
            Runtime.getRuntime().addShutdownHook(hook);
            try {
                if (open) {
                    open(server);
                }
                server.await(length, quiet).ifPresent(why -> console.note().accept("ui: stops, because " + why + "."));
            } finally {
                Runtime.getRuntime().removeShutdownHook(hook);
            }
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "cannot listen on " + (listen == null ? "port " + port : Text.oneLine(listen))
                    + ": " + Text.oneLine(e.getMessage()));
        }
        return ExitCode.SUCCESS.code();
    }
}
