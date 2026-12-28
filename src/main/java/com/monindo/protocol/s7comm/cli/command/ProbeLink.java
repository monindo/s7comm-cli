package com.monindo.protocol.s7comm.cli.command;

import static com.monindo.protocol.s7comm.cli.command.CpuTarget.await;

import com.monindo.protocol.s7comm.ConnectionRefusedException;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7CertificateException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.client.ClientLimits;
import com.monindo.protocol.s7comm.client.ConnectionInfo;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.CpuCertificate;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.SessionInfo;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** The connections of a run of {@code probe} or {@code probe-write}: at most one of each protocol. Close it at the end. */
final class ProbeLink implements AutoCloseable {

    /** The last slot of the search. */
    static final int LAST_SLOT = 4;

    private final Console console;
    private final ProbeRun run;
    private final List<AutoCloseable> open = new ArrayList<>();
    private Target classicTarget;
    private Target plusTarget;
    private S7Client classic;
    private S7PlusClient plus;
    private ConnectionInfo info;
    private boolean answered;
    private S7Exception silent;

    ProbeLink(Console console, ProbeRun run, Target target) {
        this.console = console;
        this.run = run;
        this.classicTarget = target;
        run.setting("timeoutMs", target.timeout().toMillis());
    }

    /** The client of S7comm, or {@code null} when the CPU gave no connection. */
    S7Client classic() {
        return classic;
    }

    /** The client of S7comm-plus, or {@code null} when the CPU gave no session. */
    S7PlusClient plus() {
        return plus;
    }

    Target classicTarget() {
        return classicTarget;
    }

    Target plusTarget() {
        return plusTarget;
    }

    /** What the CPU granted to the connection of S7comm. */
    ConnectionInfo info() {
        return info;
    }

    /** Fails when nothing answered: then there is nothing to report. */
    void reached() {
        if (!answered && silent != null) {
            throw silent;
        }
    }

    /** Notes whether the CPU answers at all. */
    private void heard(S7Exception e) {
        if (ProbeRun.isLost(e)) {
            silent = e;
        } else {
            answered = true;
        }
    }

    /** A client of S7comm for one check or for the run. It sends one request at a time, and waits after no failure. */
    S7Client classic(Target target, UnaryOperator<S7Client.Builder> more) {
        ClientLimits d = ClientLimits.defaults();
        S7Client c = more.apply(target.builder().anomalyReports(true).allowNonFiniteWrites(false).diagnostics(run::event)
                .reconnectDelay(Duration.ZERO, Duration.ZERO).limits(new ClientLimits(1, d.queuedJobs(), target.timeout(),
                        target.timeout(), d.pduLength(), d.answerOctets()))).build();
        open.add(c);
        run.count(c::statistics);
        return c;
    }

    /** A client of S7comm-plus for one check or for the run. */
    S7PlusClient plus(Target target, UnaryOperator<S7PlusClient.Builder> more) {
        S7PlusClient c = more.apply(target.plus().builder(console, target.host(), target.port(), target.timeout(), false)
                .allowSplitWrites(false).diagnostics(run::event).reconnectDelay(Duration.ZERO, Duration.ZERO)).build();
        open.add(c);
        run.count(c::statistics);
        return c;
    }

    /** Opens S7comm. Without a place, it looks for the slot first. */
    void openClassic(boolean placed) {
        if (!placed && !slots()) {
            run.notRun(ProbeRun.S7, "all checks of S7comm", "no slot from 0 to " + LAST_SLOT + " accepts a connection. Give "
                    + "--slot, or --tsaps for an S7-200 or a LOGO!");
            return;
        }
        run.setting("tsaps", classicTarget.local() + "," + classicTarget.remote());
        S7Client c = classic(classicTarget, b -> b);
        run.check(ProbeRun.S7, "connection", "the CPU grants a connection", facts -> {
            try {
                info = await(c.connect());
            } catch (S7Exception e) {
                heard(e);
                throw e;
            }
            answered = true;
            classic = c;
            facts.put("pduLength", info.pduLength());
            facts.put("parallelJobs", info.parallelJobs());
            facts.put("tpduSize", info.tpduSize());
            return ProbeRun.pass("PDU of " + info.pduLength() + " octets, " + info.parallelJobs() + " parallel jobs");
        });
        if (classic == null) {
            run.notRun(ProbeRun.S7, "all other checks of S7comm", "there is no connection");
        }
    }

    /** Tries the slots. The CPU is in the first one that gives an octet, else in the first one that connects. */
    private boolean slots() {
        int[] found = {-1, -1};
        run.check(ProbeRun.S7, "slots", "a slot accepts a connection", facts -> {
            List<Object> rows = new ArrayList<>();
            S7Exception last = null;
            for (int s = 0; s <= LAST_SLOT; s++) {
                S7Client c = classic(classicTarget.slot(s), b -> b);
                String result;
                try {
                    await(c.connect());
                    answered = true;
                    found[1] = found[1] < 0 ? s : found[1];
                    result = "accepted";
                    if (found[0] < 0 && gives(c)) {
                        found[0] = s;
                    }
                } catch (S7Exception e) {
                    heard(e);
                    last = last == null || !ProbeRun.isLost(e) ? e : last;
                    result = ProbeRun.reason(e);
                } finally {
                    c.close(); // A CPU has few connections.
                }
                rows.add(ProbeRun.map("slot", s, "result", result));
            }
            facts.put("slots", rows);
            int slot = found[0] >= 0 ? found[0] : found[1];
            if (slot < 0) {
                throw last;
            }
            classicTarget = classicTarget.slot(slot);
            facts.put("slot", slot);
            return ProbeRun.pass("the run uses the slot " + slot);
        });
        return found[1] >= 0;
    }

    private static boolean gives(S7Client c) {
        try {
            await(c.readOctets(S7Area.MARKERS, 0, 0, 1));
            return true;
        } catch (S7Exception e) {
            return false;
        }
    }

    /** Opens S7comm-plus. It trusts a certificate only if the user gave it, or says yes. */
    void openPlus(Target target) {
        plusTarget = target;
        run.setting("weakestSecurity", PlusSession.word(target.plus().security()));
        run.setting("user", target.plus().user() == null ? null : ProbeRun.text(target.plus().user()));
        run.setting("password", console.env(PlusSession.PASSWORD).isPresent()); // Whether there is one, never which.
        CpuCertificate[] shown = new CpuCertificate[1];
        S7PlusClient first = plus(target, b -> b);
        boolean weaker = target.plus().security() != SessionSecurity.TLS;
        run.check(ProbeRun.PLUS, "certificate", "the CPU shows its certificate", facts -> {
            try {
                shown[0] = await(first.readCertificate());
            } catch (S7Exception e) {
                heard(e);
                if (ProbeRun.isLost(e)) {
                    return closed(e);
                }
                boolean noTls = String.valueOf(e.getMessage()).contains("TLS");
                return noTls || ProbeRun.isRefusal(e) ? ProbeRun.absent(ProbeRun.reason(e)) : ProbeRun.verdict(e);
            }
            answered = true;
            facts.put("sha256", shown[0].sha256());
            facts.put("notBefore", shown[0].notBefore().toString());
            facts.put("notAfter", shown[0].notAfter().toString());
            facts.put("subject", ProbeRun.text(shown[0].certificate().getSubjectX500Principal()));
            facts.put("key", ProbeRun.text(shown[0].certificate().getPublicKey().getAlgorithm()));
            return ProbeRun.pass("");
        });
        if (shown[0] != null && target.plus().certificate() == null) {
            Optional<Boolean> yes = ProbeSession.ask(console, target, shown[0].sha256());
            if (!yes.orElse(false)) {
                run.notRun(ProbeRun.PLUS, "all other checks of S7comm-plus", "the certificate is not confirmed. Compare it "
                        + "with the project, then add --certificate " + shown[0].sha256());
                return;
            }
            PlusSession s = target.plus();
            plusTarget = ProbeSession.plus(target, new PlusSession(s.security(), shown[0].sha256(), s.publicKey(), s.user()));
        } else if (shown[0] == null && !weaker) {
            run.notRun(ProbeRun.PLUS, "all other checks of S7comm-plus", "there is no session over TLS. A CPU with older "
                    + "firmware can need --weakest-security session-key: everybody on the network can then read the session");
            return;
        }
        session(plusTarget);
    }

    /** A CPU that answers S7comm, and closes a connection for S7comm-plus, does not have it. */
    private ProbeRun.Result closed(S7Exception e) {
        return classic != null && !(e instanceof com.monindo.protocol.s7comm.S7TimeoutException)
                ? ProbeRun.absent("the CPU opens no session: " + ProbeRun.reason(e)) : ProbeRun.verdict(e);
    }

    private void session(Target target) {
        S7PlusClient c = plus(target, b -> b);
        run.check(ProbeRun.PLUS, "session", "a session over TLS", facts -> {
            SessionInfo s;
            try {
                s = await(c.connect());
            } catch (S7CertificateException e) {
                answered = true;
                return ProbeRun.fail(ProbeRun.reason(e));
            } catch (S7Exception e) {
                heard(e);
                return e instanceof ConnectionRefusedException || ProbeRun.isLost(e) ? closed(e) : ProbeRun.verdict(e);
            }
            answered = true;
            plus = c;
            plusTarget = ProbeSession.plus(target, new PlusSession(s.security(), s.certificateSha256().isEmpty() ? null
                    : s.certificateSha256(), target.plus().publicKey(), target.plus().user()));
            facts.put("device", ProbeRun.text(s.device()));
            facts.put("security", PlusSession.word(s.security()));
            facts.put("tls", s.tlsVersion() == null ? null : ProbeRun.text(s.tlsVersion()));
            facts.put("access", s.access().toString());
            facts.put("hasProject", s.hasProject());
            return s.security() == SessionSecurity.TLS ? ProbeRun.pass("")
                    : ProbeRun.variant("the CPU needs --weakest-security " + PlusSession.word(s.security()));
        });
        if (plus == null) {
            run.notRun(ProbeRun.PLUS, "all other checks of S7comm-plus", "there is no session");
        }
    }

    @Override
    public void close() {
        for (AutoCloseable c : open) {
            try {
                c.close();
            } catch (Exception e) {
                console.note().accept("s7: a connection did not close: " + e.getClass().getSimpleName());
            }
        }
    }

    /** What two ways to read the same values give. A value that moves gives no verdict on the second way. */
    static ProbeRun.Result compare(java.util.function.Supplier<List<Object>> first,
            java.util.function.Supplier<List<Object>> second, Map<String, Object> facts) {
        List<Object> a = first.get();
        List<Object> b = second.get();
        facts.put("values", a.size());
        if (a.equals(b)) {
            return ProbeRun.pass("equal values");
        }
        if (!a.equals(first.get())) {
            return ProbeRun.pass("the values move: no comparison");
        }
        facts.put("first", ProbeRun.text(a));
        facts.put("second", ProbeRun.text(b));
        return ProbeRun.fail("two ways to read give different values");
    }
}
