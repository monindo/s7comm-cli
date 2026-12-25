package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.S7CertificateException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7PasswordException;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.SessionInfo;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** A command that talks to one CPU over S7comm-plus. */
abstract class PlusTarget extends BaseCommand {

    @Parameters(index = "0", paramLabel = "HOST", description = "The CPU: its IP address, its host name, or its name in the "
            + "site profile.")
    private String host;

    @Option(names = "--site", paramLabel = "PROFILE", description = "The site profile. It can give the host, the port, the "
            + "timeout and the certificate. Also with S7_SITE in the environment.")
    private String site;

    @Option(names = "--port", description = "The TCP port. Default: 102.")
    private Integer port;

    @Option(names = "--timeout", paramLabel = "DURATION", description = "The time to wait for an answer, for example "
            + "500ms or 5s. Default: 5s.")
    private String timeout;

    @Option(names = "--certificate", paramLabel = "SHA256", description = "The SHA-256 of the certificate of the CPU. Without "
            + "it, the command shows the certificate and stops.")
    private String certificate;

    @Option(names = "--ca", paramLabel = "FILE", description = "A PEM file with the certificate authority of the project, "
            + "instead of --certificate. The certificate of the CPU must name the host.")
    private Path authority;

    @Option(names = "--user", description = "The user, for a CPU with user names. The password is in S7_PASSWORD in the "
            + "environment.")
    private String user;

    @Option(names = "--weakest-security", paramLabel = "PROTECTION", description = "The weakest protection to accept: tls, "
            + "session-key for a CPU without TLS, or none. Default: tls. Everybody on the network can read a session "
            + "without TLS.")
    private String weakest;

    @Option(names = "--public-key", paramLabel = "KEY", description = "The public key of a CPU without TLS, when the command "
            + "says that it does not know it.")
    private String publicKey;

    private Target target;
    private Map<String, String> variables = Map.of();

    PlusTarget(Console console) {
        super(console);
    }

    final String host() {
        return host;
    }

    /** The CPU of the command line. It has no TSAPs: S7comm-plus always uses the same ones. */
    final Target target() {
        if (target == null) {
            Optional<SiteProfile> profile = CpuOptions.profile(console(), site);
            Optional<SiteProfile.Cpu> cpu = CpuOptions.cpu(console(), profile, host);
            Optional<SiteProfile.Plus> plus = cpu.map(SiteProfile.Cpu::plus);
            variables = plus.map(SiteProfile.Plus::variables).orElse(Map.of());
            PlusSession session = new PlusSession(security(plus), Optional.ofNullable(certificate).or(() -> authority != null
                    ? Optional.empty() : plus.flatMap(SiteProfile.Plus::certificate)).orElse(null),
                    Optional.ofNullable(publicKey).or(() -> plus.flatMap(SiteProfile.Plus::publicKey)).orElse(null),
                    Optional.ofNullable(user).or(() -> plus.flatMap(SiteProfile.Plus::user)).orElse(null));
            Duration wait = CpuOptions.timeout(Optional.ofNullable(timeout).or(() -> cpu.flatMap(SiteProfile.Cpu::timeout))
                    .orElse("5s"));
            target = new Target(host, cpu.map(SiteProfile.Cpu::host).orElse(host), Optional.ofNullable(port)
                    .or(() -> cpu.flatMap(SiteProfile.Cpu::port)).orElse(S7PlusClient.DEFAULT_PORT), 0, ConnectionType.PG,
                    null, null, wait, false, Map.of(), profile, session);
        }
        return target;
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

    /** The variables that the site profile names: the name in the CPU, by the name in the profile. */
    final Map<String, String> variables() {
        target();
        return variables;
    }

    /** The name in the CPU of a variable of the command line. */
    final String variable(String text) {
        return variables().getOrDefault(text, text);
    }

    /** The name in the site profile of a variable of the command line, or {@code null}. */
    final String nameOf(String text) {
        return variables().containsKey(text) ? text : null;
    }

    private static KeyStore authority(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, null);
            for (Certificate c : CertificateFactory.getInstance("X.509").generateCertificates(in)) {
                store.setCertificateEntry("ca" + store.size(), c);
            }
            return store;
        } catch (IOException | GeneralSecurityException e) {
            throw new CliException(ExitCode.USAGE, "--ca: cannot read certificates from " + file);
        }
    }

    private S7PlusClient client() {
        Target t = target();
        if (certificate != null && authority != null) {
            throw new CliException(ExitCode.USAGE, "give --certificate or --ca, not both");
        }
        S7PlusClient.Builder b = t.plus().builder(console(), t.host(), t.port(), t.timeout(), unchecked());
        if (authority != null) {
            b.trustStore(authority(authority));
        }
        return b.build();
    }

    /** The library names its settings. This names the options for them. */
    private Optional<String> hint(S7Exception e) {
        String failure = String.valueOf(e.getMessage());
        if (e instanceof S7PasswordException p && p.reason() == S7PasswordException.Reason.MISSING) {
            return Optional.of("give the password in " + PlusSession.PASSWORD + " in the environment");
        }
        if (e instanceof S7CertificateException c && c.reason() == S7CertificateException.Reason.NOT_TRUSTED_YET) {
            return Optional.of("give the certificate with --certificate, after you compared it");
        }
        if (failure.contains("weakestSecurity")) {
            return Optional.of("--weakest-security accepts a session without TLS. Everybody on the network can then read it");
        }
        return failure.contains("cpuPublicKey") ? Optional.of("give the key with --public-key") : Optional.empty();
    }

    /** Whether a write may go to a program that the CPU cannot check. */
    boolean unchecked() {
        return false;
    }

    /** Does the work of the command with an open session. */
    abstract int run(S7PlusClient client) throws IOException, InterruptedException;

    @Override
    public Integer call() throws IOException, InterruptedException {
        try (S7PlusClient client = client()) {
            try {
                if (connects()) {
                    SessionInfo s = CpuTarget.await(client.connect());
                    target = target.with(new PlusSession(s.security(), s.certificateSha256(), target.plus().publicKey(),
                            target.plus().user()));
                }
                return run(client);
            } catch (S7Exception e) {
                if (console().via() == Console.Via.CLI) {
                    hint(e).ifPresent(h -> console().note().accept("s7: " + h));
                }
                throw e;
            }
        }
    }

    /** Whether the command needs a session. */
    boolean connects() {
        return true;
    }
}
