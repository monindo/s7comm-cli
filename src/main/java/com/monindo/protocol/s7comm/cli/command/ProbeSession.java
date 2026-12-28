package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Question;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import picocli.CommandLine.Option;

/** The options of a session of S7comm-plus, for the commands that use both protocols. */
final class ProbeSession {

    @Option(names = "--certificate", paramLabel = "SHA256", description = "The SHA-256 of the certificate of the CPU, for "
            + "S7comm-plus. Without it, the command shows the certificate and asks. A yes counts for this run only.")
    private String certificate;

    @Option(names = "--user", description = "The user, for a CPU with user names. The password is in S7_PASSWORD in the "
            + "environment.")
    private String user;

    @Option(names = "--weakest-security", paramLabel = "PROTECTION", description = "The weakest protection of S7comm-plus to "
            + "accept: tls, session-key for a CPU without TLS, or none. Default: tls. Everybody on the network can read a "
            + "session without TLS.")
    private String weakest;

    @Option(names = "--public-key", paramLabel = "KEY", description = "The public key of a CPU without TLS, when the command "
            + "says that it does not know it.")
    private String publicKey;

    /** Whether the user or the profile says how to open a session. */
    boolean given(Target classic) {
        return certificate != null || weakest != null || profile(classic).filter(SiteProfile.Plus::usable).isPresent();
    }

    private static Optional<SiteProfile.Plus> profile(Target classic) {
        return classic.site().map(p -> p.cpus().get(classic.name())).map(SiteProfile.Cpu::plus);
    }

    /** The name in the CPU of a variable of the command line. */
    static String variable(Target classic, String text) {
        return profile(classic).map(p -> p.variables().get(text)).orElse(text);
    }

    /** The same CPU, for S7comm-plus. */
    Target target(Target classic) {
        Optional<SiteProfile.Plus> plus = profile(classic);
        return plus(classic, new PlusSession(security(plus), Optional.ofNullable(certificate)
                .or(() -> plus.flatMap(SiteProfile.Plus::certificate)).orElse(null), Optional.ofNullable(publicKey)
                        .or(() -> plus.flatMap(SiteProfile.Plus::publicKey)).orElse(null),
                Optional.ofNullable(user).or(() -> plus.flatMap(SiteProfile.Plus::user)).orElse(null)));
    }

    /** The CPU with a session. Its variables that the profile names stay out: the report has the names of the CPU. */
    static Target plus(Target t, PlusSession session) {
        return new Target(t.name(), t.host(), t.port(), 0, ConnectionType.PG, null, null, t.timeout(), false, Map.of(),
                t.site(), session);
    }

    private SessionSecurity security(Optional<SiteProfile.Plus> plus) {
        if (weakest == null) {
            return plus.flatMap(SiteProfile.Plus::weakestSecurity).orElse(SessionSecurity.TLS);
        }
        try {
            return PlusSession.security(weakest);
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, "--weakest-security must be tls, session-key or none");
        }
    }

    /** Asks a person to trust a certificate for this run. Empty when nobody can answer. */
    static Optional<Boolean> ask(Console console, Target target, String sha256) {
        String name = ProbeRun.text(target.name());
        return console.confirm().ask(new Question(Question.Kind.CERTIFICATE, "the certificate of " + name + " has the SHA-256 " + sha256
                + ". Compare it with the project. Trust it for this run?", List.of(new Question.Item(name, "trust the certificate for this run",
                sha256, null, null)), null));
    }
}
