package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.SessionInfo;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** The clients of a command that talks to several CPUs: at most one of each protocol for a CPU. Close it at the end. */
final class Connections implements AutoCloseable {

    /** A CPU by address. */
    record Classic(Target target, S7Client client) {
    }

    /** A CPU by name, with its open session. */
    record Named(Target target, S7PlusClient client, Map<String, String> variables) {
    }

    private final Console console;
    private final CpuOptions options;
    private final boolean unchecked;
    private final Optional<SiteProfile> profile;
    private final Map<String, Classic> classic = new LinkedHashMap<>();
    private final Map<String, Named> named = new LinkedHashMap<>();

    Connections(Console console, CpuOptions options) {
        this(console, options, false);
    }

    /** With {@code unchecked}, writes by name go also to a program that the CPU cannot check. */
    Connections(Console console, CpuOptions options, boolean unchecked) {
        this.unchecked = unchecked;
        this.console = console;
        this.options = options;
        this.profile = options.profile(console);
    }

    Optional<SiteProfile> profile() {
        return profile;
    }

    Classic classic(String cpu) {
        return classic.computeIfAbsent(cpu, c -> {
            Target t = options.target(console, c);
            return new Classic(t, t.builder().build());
        });
    }

    /** Whether the profile says how to open a session by name. */
    boolean usable(String cpu) {
        return CpuOptions.cpu(console, profile, cpu).filter(c -> c.plus().usable()).isPresent();
    }

    Named named(String cpu) {
        Named open = named.get(cpu);
        if (open != null) {
            return open;
        }
        SiteProfile.Cpu c = CpuOptions.cpu(console, profile, cpu).filter(x -> x.plus().usable()).orElseThrow(
                () -> new CliException(ExitCode.USAGE, "variables of " + Text.oneLine(cpu) + " need a site profile with "
                        + "the certificate of this CPU, or its weakestSecurity"));
        SiteProfile.Plus plus = c.plus();
        PlusSession session = new PlusSession(plus.weakestSecurity().orElse(SessionSecurity.TLS),
                plus.certificate().orElse(null), plus.publicKey().orElse(null), plus.user().orElse(null));
        Target t = new Target(cpu, c.host(), c.port().orElse(S7PlusClient.DEFAULT_PORT), 0, ConnectionType.PG, null, null,
                CpuOptions.timeout(null, Optional.of(c), profile, "5s"), false, Map.of(), profile, session);
        S7PlusClient client = session.builder(console, t.host(), t.port(), t.timeout(), unchecked).build();
        boolean ok = false;
        try {
            SessionInfo s = CpuTarget.await(client.connect());
            Named n = new Named(t.with(new PlusSession(s.security(), s.certificateSha256(), session.publicKey(),
                    session.user())), client, plus.variables());
            named.put(cpu, n);
            ok = true;
            return n;
        } finally {
            if (!ok) {
                client.close();
            }
        }
    }

    @Override
    public void close() {
        classic.values().forEach(c -> c.client().close());
        named.values().forEach(n -> n.client().close());
    }
}
