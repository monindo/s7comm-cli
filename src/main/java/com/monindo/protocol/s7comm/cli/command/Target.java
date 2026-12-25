package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.Tsap;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.client.ClientLimits;
import com.monindo.protocol.s7comm.client.S7Client;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * One CPU, with every setting of its connection.
 *
 * @param name      the host as the command line gives it: a name of the site profile, or an address
 * @param host      the address or the name of the host
 * @param port      the TCP port
 * @param rack      the rack
 * @param type      the kind of connection
 * @param local     the TSAP of this side, or {@code null} for S7comm-plus
 * @param remote    the TSAP of the CPU, or {@code null} for S7comm-plus
 * @param timeout   the time to wait for an answer
 * @param reports   whether the client logs anomaly reports
 * @param addresses the named addresses of the CPU
 * @param site      the site profile
 * @param plus      the S7comm-plus session, or {@code null} for S7comm
 */
record Target(String name, String host, int port, int rack, ConnectionType type, Tsap local, Tsap remote,
        Duration timeout, boolean reports, Map<String, S7Address> addresses, Optional<SiteProfile> site, PlusSession plus) {

    S7Client.Builder builder() {
        ClientLimits d = ClientLimits.defaults();
        // A person who types NaN means it.
        return S7Client.builder(host).port(port).tsaps(local, remote).anomalyReports(reports).allowNonFiniteWrites(true)
                .limits(new ClientLimits(d.parallelJobs(), d.queuedJobs(), timeout, timeout, d.pduLength(),
                        d.answerOctets()));
    }

    /** The same CPU, with another slot. */
    Target slot(int slot) {
        return new Target(name, host, port, rack, type, local, Tsap.of(type, rack, slot), timeout, reports, addresses,
                site, plus);
    }

    /** The connection, for the audit trail: what undo needs to find the same CPU again. It has no secret. */
    Map<String, Object> connection() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("host", host);
        m.put("port", port);
        if (plus == null) {
            m.put("tsaps", local + "," + remote);
        } else {
            m.put("protocol", PlusSession.PROTOCOL);
            m.putAll(plus.json());
        }
        return m;
    }

    /** The same CPU, with the session that is open. */
    Target with(PlusSession session) {
        return new Target(name, host, port, rack, type, local, remote, timeout, reports, addresses, site, session);
    }

    /** An address of the command line: a name of the site profile, or an address. */
    S7Address address(String text) {
        S7Address named = addresses.get(text);
        try {
            return named != null ? named : S7Address.parse(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage() + ": " + text + (addresses.isEmpty() ? ""
                    : "; the site profile has no such name for " + name), e);
        }
    }
}
