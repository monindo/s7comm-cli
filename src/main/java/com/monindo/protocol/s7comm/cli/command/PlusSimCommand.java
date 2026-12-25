package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.serve.Place;
import com.monindo.protocol.s7comm.cli.serve.SymbolTree;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 plus sim}: a simulated CPU that speaks S7comm-plus. */
@Command(name = "sim", description = "Simulate an S7-1500 over S7comm-plus and TLS. By default only this computer reaches it, "
        + "and clients can only read. It shows the SHA-256 of its certificate, a new one at each start.")
final class PlusSimCommand extends BaseCommand {

    private static final Pattern VARIABLE = Pattern.compile(
            "(?:([^.:=\"]+)\\.)?([^.:=\"]+):([A-Za-z_0-9]+)(?:\\[([0-9]{1,5})])?(?:=(.*))?", Pattern.DOTALL);

    private static final int LONGEST_TEXT = 254;
    /** An S7-1500 whose form of password works on every Java. */
    private static final CpuIdentity IDENTITY = new CpuIdentity("6ES7 512-1CK01-0AB0", "2.9.0", "s7-sim", "s7-sim", "", "",
            "");

    @Option(names = "--bind", paramLabel = "ADDRESS", description = "The local address. Default: ${DEFAULT-VALUE}, this "
            + "computer only.", defaultValue = "127.0.0.1")
    private String bind;

    @Option(names = "--port", description = "The TCP port; 0 takes a free one. Default: ${DEFAULT-VALUE}. Many systems let "
            + "only privileged programs open a port under 1024.", defaultValue = "102")
    private int port;

    @Option(names = "--var", paramLabel = "NAME:TYPE=VALUE", description = "A variable, for example Tank.level:REAL=12.5, "
            + "Tank.name:STRING[20]=water, 'Tank.counts:INT[3]=1 2 3', or Start:BOOL for a tag. Default: Tank.level and "
            + "Tank.count.")
    private List<String> variables;

    @Option(names = "--from", paramLabel = "SNAPSHOT", description = "Start with the variables of a file of s7 plus snapshot. "
            + "Elements of arrays of structures are left out. It goes without --var.")
    private Path from;

    @Option(names = "--allow-writes", description = "Let clients write every variable.")
    private boolean writes;

    @Option(names = "--allow-control", description = "Let clients set the clock, stop and start the simulated CPU.")
    private boolean control;

    @Option(names = "--weakest-security", paramLabel = "PROTECTION", description = "The weakest protection to accept: tls, "
            + "session-key or none. Default: ${DEFAULT-VALUE}. With session-key or none the command prints its public key, a "
            + "new one at each start.", defaultValue = "tls")
    private String weakest;

    @Option(names = "--no-tls", description = "Refuse TLS, as old firmware does. It needs --weakest-security.")
    private boolean noTls;

    @Option(names = "--for", paramLabel = "DURATION", description = "Stop after this time. Default: ${DEFAULT-VALUE}.",
            defaultValue = "24h")
    private String duration;

    PlusSimCommand(Console console) {
        super(console);
    }

    /** One variable of the command line. */
    private record Variable(String block, String name, S7Type type, int size, String value) {

        static Variable parse(String text) {
            Matcher m = VARIABLE.matcher(text);
            if (!m.matches()) {
                throw new CliException(ExitCode.USAGE, "--var needs NAME:TYPE=VALUE, for example Tank.level:REAL=12.5");
            }
            try {
                return new Variable(m.group(1) == null ? "" : m.group(1), m.group(2), S7Type.valueOf(m.group(3)),
                        m.group(4) == null ? 0 : Integer.parseInt(m.group(4)), m.group(5));
            } catch (IllegalArgumentException e) {
                throw new CliException(ExitCode.USAGE, "--var: unknown type " + m.group(3));
            }
        }

        boolean isText() {
            return type == S7Type.STRING || type == S7Type.WSTRING;
        }

        int count() {
            return isText() || size == 0 ? 1 : size;
        }

        void add(SymbolMemory.Members m) {
            if (isText()) {
                m.text(name, type, size == 0 ? 80 : size);
            } else if (size > 0) {
                m.array(name, type, 0, size - 1);
            } else {
                m.variable(name, type);
            }
        }

        String path() {
            return (block.isEmpty() ? "" : "\"" + block + "\".") + "\"" + name + "\"";
        }
    }

    private SymbolMemory memory() {
        if (from != null && variables != null) {
            throw new CliException(ExitCode.USAGE, "--from goes without --var");
        }
        if (from != null) {
            List<Snapshot.Entry> start = Snapshot.read(from).values().stream().filter(v -> v.error() == null).toList();
            if (start.isEmpty() || start.stream().anyMatch(v -> v.variable() == null)) {
                throw new CliException(ExitCode.USAGE, "--from needs a snapshot of variables by name");
            }
            // A snapshot does not say the longest length of a text.
            List<String> without = new ArrayList<>();
            SymbolMemory memory = new SymbolTree(without::add).memory(start.stream().map(Snapshot.Entry::variable)
                    .map(v -> new Place.Variable(v.name(), v.type(), v.type() == S7Type.STRING || v.type() == S7Type.WSTRING
                            ? LONGEST_TEXT : 0, v.count())).toList());
            for (Snapshot.Entry e : start) {
                if (without.contains(e.variable().name())) {
                    SimCommand.note(console(), "not in the simulated CPU: " + e.variable().name());
                } else {
                    memory.set(e.variable().name(), e.typed());
                }
            }
            return memory;
        }
        if (variables == null) {
            variables = List.of("Tank.level:REAL=12.5", "Tank.count:INT=0");
        }
        Map<String, List<Variable>> blocks = new LinkedHashMap<>();
        for (String v : variables) {
            Variable parsed = Variable.parse(v);
            blocks.computeIfAbsent(parsed.block(), b -> new ArrayList<>()).add(parsed);
        }
        SymbolMemory.Builder b = SymbolMemory.builder();
        int number = 0;
        for (Map.Entry<String, List<Variable>> e : blocks.entrySet()) {
            if (e.getKey().isEmpty()) {
                b.tags(S7Area.MARKERS, m -> e.getValue().forEach(v -> v.add(m)));
            } else {
                b.dataBlock(++number, e.getKey(), m -> e.getValue().forEach(v -> v.add(m)));
            }
        }
        SymbolMemory memory = b.build();
        blocks.values().forEach(l -> l.stream().filter(v -> v.value() != null).forEach(v -> memory.set(v.path(),
                ValueText.parse(v.name(), v.type(), v.count(), v.count() == 1 ? List.of(v.value())
                        : List.of(v.value().split(" "))))));
        return memory;
    }

    @Override
    public Integer call() throws InterruptedException {
        Duration length = WatchCommand.parse("--for", duration);
        InetSocketAddress local = SimCommand.local(bind, port);
        S7PlusServer.Builder b = S7PlusServer.builder(local).memory(memory()).identity(IDENTITY).policy(SimCommand.policy(writes, control))
                .onWrite(w -> SimCommand.note(console(), w.client() + " wrote " + w.name() + " = "
                        + ValueText.text(w.value().elements().size(), w.value())))
                .onStateChange(s -> SimCommand.note(console(), "the state is " + s))
                .diagnostics(e -> SimCommand.event(console(), e));
        SessionSecurity security;
        try {
            security = PlusSession.security(weakest);
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, "--weakest-security must be tls, session-key or none");
        }
        if (noTls && security == SessionSecurity.TLS) {
            throw new CliException(ExitCode.USAGE, "--no-tls needs --weakest-security session-key or none");
        }
        b.weakestSecurity(security).offerTls(!noTls);
        console().env(PlusSession.PASSWORD).ifPresent(p -> b.password(p.toCharArray()));
        try (S7PlusServer server = b.build()) {
            server.start();
            SimCommand.note(console(), "serving on " + server.address() + "; Ctrl+C stops");
            SimCommand.note(console(), "certificate " + server.certificateSha256());
            if (security != SessionSecurity.TLS) {
                SimCommand.note(console(), "public key " + server.cpuPublicKey());
            }
            TimeUnit.MILLISECONDS.sleep(length.toMillis());
        } catch (IOException e) {
            throw SimCommand.cannotListen(local, e);
        }
        return ExitCode.SUCCESS.code();
    }
}
