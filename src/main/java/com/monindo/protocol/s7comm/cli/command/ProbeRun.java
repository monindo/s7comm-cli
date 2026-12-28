package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionClosedException;
import com.monindo.protocol.s7comm.ConnectionRefusedException;
import com.monindo.protocol.s7comm.CpuIdentity;
import com.monindo.protocol.s7comm.S7ErrorException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7ItemException;
import com.monindo.protocol.s7comm.S7PasswordException;
import com.monindo.protocol.s7comm.S7PlusErrorException;
import com.monindo.protocol.s7comm.S7SymbolException;
import com.monindo.protocol.s7comm.S7TimeoutException;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.diagnostics.DiagnosticEvent;
import com.monindo.protocol.s7comm.diagnostics.Statistics;
import java.io.IOException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * One run of {@code probe} or {@code probe-write}: its checks with their verdicts, what did not run, and the report. The
 * report holds the address, the names and the values of the CPU, and never a password. Nothing sends it.
 */
final class ProbeRun implements AutoCloseable {

    /** Where the user can send a report. */
    static final String MAIL = "dev@monindo.com";
    /** The two protocols, as the report names them. */
    static final String S7 = "s7comm";
    static final String PLUS = PlusSession.PROTOCOL;

    /** The protocol permits the answer. */
    static final String PASS = "pass";
    /** The CPU needs a known variant, and the client works with it. */
    static final String VARIANT = "variant";
    /** A difference to investigate, in the CPU or in the command. */
    static final String FAIL = "fail";
    /** The CPU does not have the function, or does not permit it. */
    static final String NOT_APPLICABLE = "not-applicable";
    /** No answer. */
    static final String NO_ANSWER = "no-answer";

    /** Longest text of a detail or of a value in the report. */
    static final int MAX_TEXT = 500;
    private static final int MAX_ANOMALIES = 8;
    private static final int MAX_EVENTS = 100;

    /** Kept here: the logging system holds loggers weakly, and a lost logger loses its handler. */
    private static final Logger ANOMALY_LOGGER = Logger.getLogger("com.monindo.protocol.s7comm.anomaly");
    private static final SecureRandom RANDOM = new SecureRandom();

    /** A verdict and its explanation. */
    record Result(String outcome, String detail) {
    }

    /** What a check does. It puts what it measured in {@code facts}. */
    @FunctionalInterface
    interface Body {
        /** Runs the check; a failure of the library becomes a verdict. */
        Result run(Map<String, Object> facts);
    }

    private record Check(String protocol, String name, Result result, String expected, long requests,
            Map<String, Object> facts) {
    }

    private final Console console;
    private final String command;
    private final String cpu;
    private final String id = String.format("%08x", RANDOM.nextInt());
    private final Instant time = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private final List<Check> checks = new ArrayList<>();
    private final List<Map<String, Object>> notRun = new ArrayList<>();
    private final List<Object> anomalies = new CopyOnWriteArrayList<>();
    private final List<String> events = new CopyOnWriteArrayList<>();
    private final Handler handler = new Collector(anomalies);
    private final Map<String, Object> settings = new LinkedHashMap<>();
    private final List<Supplier<Statistics>> clients = new ArrayList<>();
    private final boolean parent;
    private Map<String, Object> identity;

    ProbeRun(Console console, String command, String cpu, boolean echo) {
        this.console = console;
        this.command = command;
        this.cpu = cpu;
        ANOMALY_LOGGER.addHandler(handler);
        // The report has them. Without --anomaly-reports, they do not go to the standard error too.
        parent = ANOMALY_LOGGER.getUseParentHandlers();
        ANOMALY_LOGGER.setUseParentHandlers(parent && echo);
    }

    static Result pass(String detail) {
        return new Result(PASS, detail);
    }

    static Result variant(String detail) {
        return new Result(VARIANT, detail);
    }

    static Result fail(String detail) {
        return new Result(FAIL, detail);
    }

    static Result absent(String detail) {
        return new Result(NOT_APPLICABLE, detail);
    }

    /** A JSON object from names and values. */
    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }

    /** Text of a CPU for the report: on one line, printable, and cut. */
    static String text(Object o) {
        return text(o, MAX_TEXT);
    }

    /** Text of a CPU for the report: on one line, printable, and cut at a length. */
    static String text(Object o, int max) {
        StringBuilder sb = new StringBuilder();
        String escaped = Text.oneLine(Text.escape(String.valueOf(o)));
        for (int i = 0; i < escaped.length() && sb.length() < max; i++) {
            char c = escaped.charAt(i);
            if (Character.isSurrogate(c) || Character.getType(c) == Character.FORMAT) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.length() <= max ? sb.toString() : sb.substring(0, max);
    }

    /** Whether a request got no answer. */
    static boolean isLost(RuntimeException e) {
        return e instanceof S7TimeoutException || e instanceof ConnectionClosedException;
    }

    /** Whether the CPU answered that it does not do it. */
    static boolean isRefusal(S7Exception e) {
        return e instanceof S7ErrorException || e instanceof S7ItemException || e instanceof S7PlusErrorException
                || e instanceof ConnectionRefusedException || e instanceof S7PasswordException
                || e instanceof S7SymbolException s && s.reason() == S7SymbolException.Reason.TYPE_NOT_SUPPORTED;
    }

    /** A failure in words, without a verdict. */
    static String reason(RuntimeException e) {
        Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
        return text(cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
    }

    /** The verdict of a failure that a check did not expect. */
    static Result verdict(RuntimeException failure) {
        if (!(failure instanceof S7Exception e)) {
            return fail("unexpected: " + reason(failure));
        }
        return isLost(e) ? new Result(NO_ANSWER, reason(e)) : isRefusal(e) ? absent(reason(e)) : fail(reason(e));
    }

    /** A setting of the run, in the report. */
    void setting(String name, Object value) {
        settings.put(name, value);
    }

    /** Keeps the first identity that a protocol gives. */
    void identity(CpuIdentity i) {
        if (identity == null) {
            identity = new LinkedHashMap<>();
            Snapshot.identity(i).forEach((k, v) -> identity.put(k, text(v == null ? "" : v)));
        }
    }

    /** Counts the requests of a client in the checks. */
    void count(Supplier<Statistics> statistics) {
        clients.add(statistics);
    }

    /** Keeps an event of a client that can explain a difference. */
    void event(DiagnosticEvent e) {
        switch (e.type()) {
            case REQUEST, SUCCESS, FAILURE, TIMEOUT, RETRY, CONNECTION_OPENED, CONNECTION_CLOSED -> {
            }
            default -> {
                if (events.size() < MAX_EVENTS) {
                    events.add(text(e.type() + ": " + e.detail()));
                }
            }
        }
    }

    private long requests() {
        return clients.stream().mapToLong(c -> c.get().count(DiagnosticEvent.Type.REQUEST)).sum();
    }

    /** Runs one check and keeps its verdict. */
    Result check(String protocol, String name, String expected, Body body) {
        long before = requests();
        Map<String, Object> facts = new LinkedHashMap<>();
        Result r;
        try {
            r = body.run(facts);
        } catch (S7Exception e) {
            r = verdict(e);
        } catch (CliException e) {
            throw e;
        } catch (RuntimeException e) {
            // The CPU gave something that the library cannot use: the other checks still run, and each value goes back.
            r = verdict(e);
        }
        checks.add(new Check(protocol, text(name), new Result(r.outcome(), text(r.detail())), expected,
                requests() - before, facts));
        return r;
    }

    /** Whether the report is the last one of the run. An earlier one stays when the process ends in the middle. */
    void complete(boolean complete) {
        setting("complete", complete);
    }

    /** Notes a check that did not run, and why. */
    void notRun(String protocol, String name, String why) {
        notRun.add(map("protocol", protocol, "name", text(name), "reason", text(why)));
    }

    /** Whether a check has this outcome. */
    boolean has(String outcome) {
        return checks.stream().anyMatch(c -> c.result().outcome().equals(outcome));
    }

    /** The report, with the fields that only one command has. */
    Map<String, Object> document(String schema, Map<String, Object> more) {
        Map<String, Object> report = map("schema", schema, "id", id, "time", time.toString(), "tool",
                map("s7comm-cli", RootCommand.version(), "s7comm-common", RootCommand.version("common"), "s7comm-client",
                        RootCommand.version("client")), "java", text(Runtime.version()), "os",
                text(System.getProperty("os.name", "unknown")), "cpu", text(cpu), "settings", settings, "identity", identity,
                "checks", checks.stream().map(c -> map("protocol", c.protocol(), "name", c.name(), "outcome",
                        c.result().outcome(), "expected", c.expected(), "detail", c.result().detail(), "requests",
                        c.requests(), "facts", c.facts())).toList(), "notRun", List.copyOf(notRun));
        report.putAll(more);
        report.put("events", List.copyOf(events));
        report.put("anomalies", new ArrayList<>(anomalies));
        return report;
    }

    /** Where the report goes: the file of the user, or a new name in the working directory. */
    Path file(Path chosen) {
        return (chosen != null ? chosen : Path.of(command + "-" + time.toString().substring(0, 10).replace("-", "") + "-"
                + id + ".json")).toAbsolutePath();
    }

    static void write(Path file, Map<String, Object> report) {
        try {
            SecureFiles.write(file, Json.write(report, true) + "\n");
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "cannot write " + Text.oneLine(file.toString()) + ": "
                    + SecureFiles.reason(e) + ". --file gives another place for the report");
        }
    }

    /** What the user can do with the report. */
    void end(Path file) {
        console.note().accept("report written: " + Text.oneLine(file.toString()));
        console.note().accept("It holds the address, the names and the values of the device.");
        if (anomalies.stream().anyMatch(a -> a instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("security")))) {
            console.note().accept("It can show a security problem of the library. Do not publish it. Please send it to " + MAIL
                    + " only, as the security policy of the project says.");
        } else {
            console.note().accept("Please help us: send it to " + MAIL + ", also when every check passes.");
        }
        console.note().accept("The command did not send the report.");
    }

    /** The checks as a table, then what did not run, then the number of each outcome. */
    Table table() {
        Table t = new Table("PROTOCOL", "CHECK", "OUTCOME", "REQUESTS", "DETAIL");
        Map<String, Integer> counts = new TreeMap<>();
        for (Check c : checks) {
            t.row(c.protocol(), c.name(), c.result().outcome(), c.requests(), c.result().detail());
            counts.merge(c.result().outcome(), 1, Integer::sum);
        }
        for (Map<String, Object> n : notRun) {
            t.row(n.get("protocol"), n.get("name"), "not run", 0, n.get("reason"));
        }
        List<String> parts = new ArrayList<>();
        counts.forEach((k, v) -> parts.add(v + " " + k));
        if (!notRun.isEmpty()) {
            parts.add(notRun.size() + " not run");
        }
        t.row("", "TOTAL", String.join(", ", parts), requests(), "");
        return t;
    }

    @Override
    public void close() {
        ANOMALY_LOGGER.removeHandler(handler);
        ANOMALY_LOGGER.setUseParentHandlers(parent);
    }

    /** Keeps the JSON part of each anomaly line of the libraries. */
    private static final class Collector extends Handler {

        private final List<Object> reports;

        Collector(List<Object> reports) {
            this.reports = reports;
        }

        @Override
        public void publish(LogRecord record) {
            String line = String.valueOf(record.getMessage());
            int at = line.indexOf('{');
            if (at >= 0 && reports.size() < MAX_ANOMALIES) {
                try {
                    reports.add(JsonReader.readObject(line.substring(at)));
                } catch (JsonException e) {
                    // Not a report.
                }
            }
        }

        @Override
        public void flush() {
            // Nothing is buffered.
        }

        @Override
        public void close() {
            // Nothing to release.
        }
    }
}
