package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Confirmer;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Main;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.mcp.McpServer;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 mcp}: the tools of the command for an AI agent. */
@Command(name = "mcp", description = "Serve the tools of this command to an AI agent with the Model Context Protocol (MCP), on "
        + "standard input and output. The tools are read-only, unless --allow-write is given. It stops when standard input "
        + "closes.")
public final class McpCommand implements Callable<Integer> {

    private static final int MAX_OUTPUT_CHARS = 64 << 20;
    private static final int MAX_ERROR_CHARS = 64 * 1024;

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
    private boolean help;

    @Option(names = "--site", paramLabel = "PROFILE", description = "The site profile. The agent then reaches only the CPUs "
            + "of the profile. Also with S7_SITE in the environment. The default site does not count here.")
    private String site;

    @Option(names = "--allow-write", description = "Also serve the tools write and write_variable. They change only "
            + "what mcp.writable and mcp.writableVariables of the site profile list.")
    private boolean allowWrite;

    @Option(names = "--validate-each-write", description = "With --allow-write: a person confirms each write in the "
            + "application of the agent before it is sent. An application that cannot ask cannot write.")
    private boolean validateEachWrite;

    private final Console console;

    /** Makes the command. */
    public McpCommand(Console console) {
        this.console = console;
    }

    @Override
    public Integer call() throws IOException, InterruptedException {
        Optional<SiteProfile> profile = CpuOptions.given(console, site);
        Optional<McpServer.Writes> writes = writes(profile);
        Console base = site == null ? console : console.with("S7_SITE", site);
        McpServer.Runner runner = new McpServer.Runner() {
            @Override
            public McpServer.Outcome run(List<String> args) {
                return command(base, args, q -> Optional.empty(), Console.Via.MCP, Optional.of("this tool only reads"));
            }

            @Override
            public McpServer.Outcome change(List<String> args, Confirmer confirmer) {
                return command(base, args, confirmer, Console.Via.MCP, Optional.empty());
            }
        };
        McpServer server = new McpServer(console.in().get(), line -> console.data().accept(line + "\n"), runner,
                console.note(), RootCommand.version(), Dirs.of(console).state().resolve("mcp"), Clock.systemUTC(), writes);
        console.note().accept("mcp: ready, " + (writes.isEmpty() ? "read-only tools" : "read tools, and the tools to write "
                + writes.get().allowed()) + profile.map(p -> ", site " + p.name()).orElse(""));
        server.run();
        return ExitCode.SUCCESS.code();
    }

    private Optional<McpServer.Writes> writes(Optional<SiteProfile> profile) {
        if (!allowWrite) {
            if (validateEachWrite) {
                throw new CliException(ExitCode.USAGE, "--validate-each-write goes with --allow-write");
            }
            return Optional.empty();
        }
        SafetyGate.lock(console, false, profile).ifPresent(reason -> {
            throw new CliException(ExitCode.USAGE, "--allow-write: every change is refused, because " + reason);
        });
        List<String> allowed = profile.map(p -> p.agentWrites())
                .orElse(List.of());
        if (allowed.isEmpty()) {
            throw new CliException(ExitCode.USAGE, "--allow-write needs a site profile (--site) whose mcp.writable or "
                    + "mcp.writableVariables lists what an agent may write");
        }
        String text = String.join("; ", allowed.subList(0, Math.min(20, allowed.size())))
                + (allowed.size() > 20 ? "; and " + (allowed.size() - 20) + " more" : "");
        return Optional.of(new McpServer.Writes(text, validateEachWrite));
    }

    /** Runs one command of this program, and keeps what it writes. */
    static McpServer.Outcome command(Console base, List<String> args, Confirmer confirmer, Console.Via via,
            Optional<String> lock) {
        Capture out = new Capture(MAX_OUTPUT_CHARS);
        Capture err = new Capture(MAX_ERROR_CHARS);
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(err, true);
        int code = Main.run(base.child(o, e, confirmer, via, lock), o, e, args.toArray(String[]::new));
        o.flush();
        e.flush();
        return new McpServer.Outcome(code, out.toString(), err.toString(), out.overflow());
    }

    /** Keeps text up to a limit, and cuts the rest. */
    private static final class Capture extends Writer {
        private final StringBuilder text = new StringBuilder();
        private final int max;
        private boolean overflow;

        Capture(int max) {
            this.max = max;
        }

        @Override
        public synchronized void write(char[] chars, int off, int len) {
            int room = max - text.length();
            overflow |= len > room;
            text.append(chars, off, Math.min(len, room));
        }

        @Override
        public void flush() {
            // Nothing is buffered.
        }

        @Override
        public void close() {
            // Nothing to release.
        }

        synchronized boolean overflow() {
            return overflow;
        }

        @Override
        public synchronized String toString() {
            return text.toString();
        }
    }
}
