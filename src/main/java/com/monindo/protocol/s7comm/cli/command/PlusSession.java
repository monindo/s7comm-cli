package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.client.plus.PlusLimits;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * How a session of S7comm-plus is protected.
 *
 * @param security    the weakest protection that it may have; after the connection, the one that it has
 * @param certificate the SHA-256 of the certificate, or {@code null}
 * @param publicKey   the public key of a CPU without TLS, or {@code null}
 * @param user        the user, or {@code null}
 */
record PlusSession(SessionSecurity security, String certificate, String publicKey, String user) {

    static final String PROTOCOL = "s7comm-plus";
    /** The environment variable with the password. An option would show it to every user of the computer. */
    static final String PASSWORD = "S7_PASSWORD";

    /** A protection as the command line and the files write it. */
    static String word(SessionSecurity s) {
        return s.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    static SessionSecurity security(String word) {
        return SessionSecurity.valueOf(word.toUpperCase(Locale.ROOT).replace('-', '_'));
    }

    Map<String, Object> json() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("security", word(security));
        m.put("certificateSha256", certificate);
        m.put("publicKey", publicKey);
        m.put("user", user);
        return m;
    }

    /** The session of a line of the audit trail, or empty when the line has another form. */
    static Optional<PlusSession> of(Map<?, ?> connection) {
        if (!PROTOCOL.equals(connection.get("protocol")) || !(connection.get("security") instanceof String s)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new PlusSession(security(s), text(connection.get("certificateSha256")),
                    text(connection.get("publicKey")), text(connection.get("user"))));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String text(Object o) {
        return o instanceof String s && !s.isEmpty() ? s : null;
    }

    /** A client with these settings, and the password of the environment. A long array may go in several requests. */
    S7PlusClient.Builder builder(Console console, String host, int port, Duration timeout, boolean unchecked) {
        PlusLimits d = PlusLimits.defaults();
        S7PlusClient.Builder b = S7PlusClient.builder(host).port(port).weakestSecurity(security).limits(new PlusLimits(timeout,
                d.browseTimeout(), d.connectTimeout(), d.answerOctets(), d.queuedRequests(), d.listedSymbols(),
                d.browseStep(), d.subscriptions(), d.quietCheck())).allowSplitWrites(true).allowUncheckedWrites(unchecked);
        if (certificate != null) {
            b.trustCertificate(certificate);
        }
        if (publicKey != null) {
            b.cpuPublicKey(publicKey);
        }
        Optional<String> password = console.env(PASSWORD);
        if (user != null && password.isEmpty()) {
            throw new CliException(ExitCode.USAGE, "the user " + com.monindo.protocol.s7comm.cli.output.Text.oneLine(user)
                    + " needs the password in " + PASSWORD + " in the environment");
        }
        password.filter(p -> !p.isEmpty()).ifPresent(p -> b.credentials(user == null ? "" : user, p.toCharArray()));
        return b;
    }
}
