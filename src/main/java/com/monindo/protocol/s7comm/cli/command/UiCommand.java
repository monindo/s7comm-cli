package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Confirmer;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.mcp.McpServer;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.cli.ui.UiServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 ui}: a page to read and write values. */
@Command(name = "ui", description = "Open a page for a browser of this computer: the CPUs of the site profile, their values, "
        + "and writes with a confirmation. Other computers cannot connect. It runs until Ctrl+C.")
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

    private final Console console;

    /** Makes the command. */
    public UiCommand(Console console) {
        this.console = console;
    }

    private static UiServer.Outcome outcome(McpServer.Outcome o) {
        return new UiServer.Outcome(o.code(), o.overflow() ? "" : o.out(), o.overflow() ? "the result is too large"
                : o.err());
    }

    @Override
    public Integer call() throws InterruptedException {
        Duration length = WatchCommand.parse("--for", duration);
        if (port < 0 || port > 0xFFFF) {
            throw new CliException(ExitCode.USAGE, "--port must be 0 to 65535");
        }
        Optional<SiteProfile> profile = CpuOptions.profile(console, site);
        Optional<String> lock = SafetyGate.lock(console, readOnly, profile);
        Console base = site == null ? console : console.with("S7_SITE", site);
        UiServer.Runner runner = new UiServer.Runner() {
            @Override
            public UiServer.Outcome run(List<String> args) {
                return outcome(McpCommand.command(base, args, q -> Optional.empty(), Console.Via.UI,
                        Optional.of("this request only reads")));
            }

            @Override
            public UiServer.Outcome change(List<String> args, Confirmer confirmer) {
                return outcome(McpCommand.command(base, args, confirmer, Console.Via.UI, lock));
            }
        };
        UiServer.Info info = new UiServer.Info(profile.map(SiteProfile::name).orElse(null), lock.orElse(null),
                RootCommand.version());
        try (UiServer server = UiServer.start(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), runner, info,
                Clock.systemUTC(), console.note())) {
            console.data().accept(server.url() + System.lineSeparator());
            console.note().accept("ui: open the address above in a browser of this computer. It holds the key of this "
                    + "session: do not share it. " + (lock.isEmpty() ? "Each change asks for your confirmation in the page."
                    : "Every change is refused, because " + lock.get() + ".") + " Ctrl+C stops.");
            // Ctrl+C lets the request that runs end, so that a confirmed change gets its result in the audit trail.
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
