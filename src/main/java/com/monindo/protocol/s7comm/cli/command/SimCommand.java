package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.diagnostics.DiagnosticEvent;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.S7Memory;
import com.monindo.protocol.s7comm.server.S7Server;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 sim}: a simulated CPU. */
@Command(name = "sim", description = "Simulate a CPU: serve data blocks, 256 octets of markers, inputs and outputs, 64 timers "
        + "and 64 counters. By default only this computer reaches it, and clients can only read.")
public final class SimCommand extends BaseCommand {

    @Option(names = "--bind", paramLabel = "ADDRESS", description = "The local address. Default: ${DEFAULT-VALUE}, this "
            + "computer only.", defaultValue = "127.0.0.1")
    private String bind;

    @Option(names = "--port", description = "The TCP port; 0 takes a free one. Default: ${DEFAULT-VALUE}. Many systems let "
            + "only privileged programs open a port under 1024.", defaultValue = "102")
    private int port;

    @Option(names = "--db", paramLabel = "NUMBER=SIZE", description = "A data block and its size in octets. Default: 1=256.")
    private Map<Integer, Integer> blocks = new TreeMap<>();

    @Option(names = "--set", paramLabel = "ADDRESS=VALUE", description = "A value at the start, for example "
            + "DB1.DBD4:REAL=12.5.")
    private List<String> values = List.of();

    @Option(names = "--allow-writes", description = "Let clients write in every area.")
    private boolean writes;

    @Option(names = "--allow-control", description = "Let clients set the clock, stop and start the simulated CPU.")
    private boolean control;

    @Option(names = "--for", paramLabel = "DURATION", description = "Stop after this time. Default: ${DEFAULT-VALUE}.",
            defaultValue = "24h")
    private String duration;

    @Option(names = "--from", paramLabel = "SNAPSHOT", description = "Start with the values of a file of s7 snapshot. The "
            + "data blocks are large enough for them.")
    private Path from;

    /** Makes the command. */
    public SimCommand(Console console) {
        super(console);
    }

    private S7Memory memory() {
        S7Memory.Builder b = S7Memory.builder().area(S7Area.MARKERS, 256).area(S7Area.INPUTS, 256)
                .area(S7Area.OUTPUTS, 256).timers(64).counters(64);
        List<Snapshot.Entry> start = from == null ? List.of() : Snapshot.read(from).values().stream()
                .filter(v -> v.error() == null).toList();
        if (start.stream().anyMatch(v -> v.address() == null)) {
            throw new CliException(ExitCode.USAGE, "--from needs a snapshot of addresses. This one has variables by name");
        }
        Map<Integer, Integer> sizes = new TreeMap<>(blocks.isEmpty() && from == null ? Map.of(1, 256) : blocks);
        for (Snapshot.Entry v : start) {
            if (v.address().area() == S7Area.DATA_BLOCK) {
                sizes.merge(v.address().dataBlock(), v.address().start() + v.address().octets(), Math::max);
            }
        }
        sizes.forEach(b::dataBlock);
        S7Memory memory = b.build();
        for (Snapshot.Entry v : start) {
            try {
                memory.set(v.address(), v.typed());
            } catch (IllegalArgumentException e) {
                note("not in the simulated CPU: " + v.address());
            }
        }
        for (String v : values) {
            int i = v.indexOf('=');
            if (i < 0) {
                throw new CliException(ExitCode.USAGE, "--set needs ADDRESS=VALUE, for example DB1.DBD4:REAL=12.5");
            }
            S7Address a = S7Address.parse(v.substring(0, i));
            memory.set(a, ValueText.parse(a, a.count() == 1 ? List.of(v.substring(i + 1))
                    : List.of(v.substring(i + 1).split(" "))));
        }
        return memory;
    }

    static AccessPolicy policy(boolean writes, boolean control) {
        AccessPolicy.Builder p = AccessPolicy.builder();
        if (writes) {
            for (S7Area a : S7Area.values()) {
                p.allowArea(a);
            }
        }
        if (control) {
            p.allowClock().allowControl();
        }
        return p.build();
    }

    static void note(Console console, String line) {
        console.note().accept(Text.oneLine(line));
    }

    private void note(String line) {
        note(console(), line);
    }

    /** The local address of the options. */
    static InetSocketAddress local(String bind, int port) {
        if (port < 0 || port > 0xFFFF) {
            throw new CliException(ExitCode.USAGE, "--port must be 0 to 65535");
        }
        try {
            return new InetSocketAddress(InetAddress.getByName(bind), port);
        } catch (UnknownHostException e) {
            throw new CliException(ExitCode.USAGE, "--bind: unknown address " + bind);
        }
    }

    static CliException cannotListen(InetSocketAddress local, IOException e) {
        return new CliException(ExitCode.INTERNAL, "cannot listen on " + local + ": " + e.getMessage()
                + (local.getPort() > 0 && local.getPort() < 1024 ? "; try --port 1102" : ""));
    }

    @Override
    public Integer call() throws InterruptedException {
        Duration length = WatchCommand.parse("--for", duration);
        InetSocketAddress local = local(bind, port);
        try (S7Server server = S7Server.builder(local).memory(memory()).policy(policy(writes, control))
                .onWrite(w -> note(w.client() + " wrote " + w.address() + " = " + w.data().hex()))
                .onStateChange(s -> note("the state is " + s)).diagnostics(e -> event(console(), e)).build()) {
            server.start();
            note("serving on " + server.address() + "; Ctrl+C stops");
            TimeUnit.MILLISECONDS.sleep(length.toMillis());
        } catch (IOException e) {
            throw cannotListen(local, e);
        }
        return ExitCode.SUCCESS.code();
    }

    static void event(Console console, DiagnosticEvent e) {
        switch (e.type()) {
            case CONNECTION_OPENED, CONNECTION_CLOSED -> note(console, e.peer() + " " + e.type() + " " + e.detail());
            case SECURITY_REFUSED, SECURITY_MALFORMED, SECURITY_OVERLOAD, NETWORK_ERROR, HANDLER_ERROR ->
                    note(console, e.type() + " " + e.peer() + " " + e.detail());
            default -> {
            }
        }
    }
}
