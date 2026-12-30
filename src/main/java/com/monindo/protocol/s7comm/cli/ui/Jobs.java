package com.monindo.protocol.s7comm.cli.ui;

import com.monindo.protocol.s7comm.cli.Confirmer;
import com.monindo.protocol.s7comm.cli.Question;
import com.monindo.protocol.s7comm.cli.StopSignal;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * The commands that the page runs. Each one is a job on its own thread. What happens to all jobs is one list of numbered events, so
 * that a page that loads again goes on where it was.
 *
 * <p>A job of an operation that changes a CPU makes a plan only, and sends nothing. Another job sends the plan that the person
 * confirmed, once. A command that asks during its run waits for the answer to that question only. One change runs at a time.
 * Thread-safe.
 */
final class Jobs implements AutoCloseable {

    private static final int MAX_RESULT_CHARS = 64 << 20;
    /** How long a plan stays valid. */
    static final Duration PLAN_TTL = Duration.ofMinutes(5);
    /** How long a question of a running command waits. No answer means no. */
    static final Duration ANSWER_TTL = Duration.ofMinutes(5);
    /** The most lines of an operation that a page can read again. */
    static final int LOG = 200;
    /** A browser keeps each integer up to this one, and changes a larger one. */
    private static final long EXACT = 1L << 53;
    private static final java.util.regex.Pattern LONG_NUMBER = java.util.regex.Pattern.compile("[0-9]{16}");
    private static final JsonReader.Limits RESULT_LIMITS = new JsonReader.Limits(MAX_RESULT_CHARS, 32, 20_000_000, 1 << 24);
    /** The most plans that wait for the confirmation of the person. */
    static final int MAX_PLANS = 16;
    /** The most events of one answer. */
    static final int BATCH = 1_000;
    private static final long MAX_RESULTS = 128L << 20;
    private static final int MAX_LINE = 1 << 20;
    private static final int MAX_ERROR = 8_192;
    private static final int MAX_CAUSES = 8;
    private static final int NOTHING_SENT = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** A request that a limit refuses now. The message is for the person. */
    static final class BusyException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        BusyException(String message) {
            super(message);
        }
    }

    private enum State { WAITING, RUNNING, DONE, CANCELLED }

    /** A plan waits for the person, was sent, or was dropped. */
    private enum Planned { ASKS, SENT, DROPPED }

    private record Plan(Job job, Question question, Instant expires) {
    }

    private record Event(long number, String job, String kind, Object data, int size) {
    }

    /** One job. The lock of the outer class guards what changes. */
    private static final class Job {
        private final String id;
        private final Operations.Operation operation;
        private final String cpu;
        private final Prepared prepared;
        private final StopSignal signal = new StopSignal();
        private final Deque<String> log = new ArrayDeque<>();
        private final Plan sends;
        private final OpenSite site;
        private State state = State.WAITING;
        private Thread thread;
        private boolean stopped;
        private Integer code;
        private String error;
        private String result;
        private String plan;
        private Question question;
        /** The identifier of the question that waits for an answer. */
        private String asking;
        private Boolean answer;
        /** Whether the person confirmed a change: from then on, an interruption can leave it in the middle. */
        private boolean confirmed;
        /** What the person confirmed during the run. */
        private Question agreed;
        /** Whether the result must stay until the person read it. */
        private boolean attention;
        private List<SessionFiles.Item> files = List.of();
        /** The names of the likely causes of its failure. */
        private volatile List<String> hints = List.of();
        /** What became of its plan, or {@code null} without a plan. */
        private Planned planned;
        private Instant started;
        private Instant ended;

        Job(String id, Operations.Operation operation, Prepared prepared, Plan sends, OpenSite site) {
            this.site = site;
            this.id = id;
            this.operation = operation;
            this.prepared = prepared;
            this.cpu = prepared.cpu();
            this.sends = sends;
        }

        /** The TCP port of its request, or {@code null}. */
        String port() {
            return prepared.args().stream().filter(a -> a.startsWith("--port=")).findFirst().map(a -> a.substring(7)).orElse(null);
        }

        /** Whether it can change something while it runs. */
        boolean changes() {
            return sends != null || operation.mode() == Operations.Mode.ASK;
        }

        boolean serves() {
            return operation.mode() == Operations.Mode.SERVE;
        }

        void log(String line) {
            log.add(line);
            while (log.size() > LOG) {
                log.remove();
            }
        }

        boolean ended() {
            return state == State.DONE || state == State.CANCELLED;
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("job", id);
            m.put("operation", operation.name());
            m.put("cpu", cpu);
            m.put("site", site.name());
            m.put("port", port());
            m.put("sends", sends != null);
            m.put("state", state.name().toLowerCase(java.util.Locale.ROOT));
            m.put("stops", stopped && state == State.RUNNING);
            m.put("planned", planned == null ? null : planned.name().toLowerCase(java.util.Locale.ROOT));
            m.put("command", prepared.line());
            m.put("started", started == null ? null : started.toString());
            m.put("ended", ended == null ? null : ended.toString());
            m.put("code", code);
            m.put("error", error);
            m.put("hints", hints);
            m.put("result", result != null);
            m.put("plan", plan);
            m.put("question", question == null ? null : question(question));
            m.put("agreed", attention && agreed != null ? question(agreed) : null);
            m.put("asking", asking);
            m.put("attention", attention);
            m.put("files", files.stream().map(SessionFiles.Item::json).toList());
            return m;
        }

        private static Map<String, Object> question(Question question) {
            List<Object> items = new ArrayList<>();
            for (Question.Item i : question.items()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("cpu", i.cpu());
                m.put("text", i.text());
                m.put("target", i.target());
                m.put("before", exact(i.before()));
                m.put("value", exact(i.value()));
                items.add(m);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", question.kind().name().toLowerCase(java.util.Locale.ROOT));
            m.put("text", question.text());
            m.put("items", items);
            m.put("name", question.name());
            return m;
        }
    }

    private final UiServer.Runner runner;
    private final UiSession session;
    private final SessionFiles files;
    private final Map<String, String> trusted = new LinkedHashMap<>();
    private final Clock clock;
    private final Consumer<String> trace;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition news = lock.newCondition();
    private final Condition answers = lock.newCondition();
    private final Condition ends = lock.newCondition();
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final Map<String, Plan> plans = new LinkedHashMap<>();
    private final Deque<Event> events = new ArrayDeque<>();
    private OpenSite site;
    /** Whether the site changes now: a task that reaches a CPU does not start. */
    private boolean changing;
    private long eventSize;
    private long last;
    private boolean closed;

    Jobs(UiServer.Runner runner, UiSession session, SessionFiles files, Clock clock, Consumer<String> trace) {
        this.runner = runner;
        this.session = session;
        this.site = session.site().at(1);
        this.files = files;
        this.clock = clock;
        this.trace = trace;
    }

    /** Whether a text is the name of a likely cause: a constant, and nothing that a device wrote. */
    private static boolean cause(String name) {
        return name != null && name.matches("[A-Z][A-Z0-9_]{0,39}");
    }

    static String random() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    /**
     * Starts an operation. One that changes a CPU makes a plan and sends nothing, or asks first.
     *
     * @return the identifier of the job
     * @throws IllegalArgumentException if an argument is not valid
     * @throws BusyException if too many jobs wait
     */
    String start(Operations.Operation operation, Object arguments, Object epoch) throws IOException {
        OpenSite open = site();
        if (operation.name().equals("site-remove") && arguments instanceof Map<?, ?> m && open.name() != null
                && open.name().equals(m.get(Operations.PROFILE))) {
            throw new IllegalArgumentException("the site " + open.name() + " is open: open another one first");
        }
        String id = random();
        Job job = new Job(id, operation, Prepared.of(operation, arguments, id, session, open, files,
                (cpu, port) -> certificate(open, cpu, port)), null, open);
        if (operation.reaches()) {
            current(open, epoch);
        }
        return add(job);
    }

    /** A request for another site than the open one. The message is for the person. */
    static final class SiteException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        SiteException(String message) {
            super(message);
        }
    }

    /** The open site. */
    OpenSite site() {
        lock.lock();
        try {
            return site;
        } finally {
            lock.unlock();
        }
    }

    private static void current(OpenSite open, Object epoch) {
        if (!open.chosen()) {
            throw new SiteException("choose a site first, or work without a site. Nothing was sent.");
        }
        if (!Long.valueOf(open.epoch()).equals(epoch)) {
            throw new SiteException("the site changed in the meantime. Nothing was sent.");
        }
    }

    /** The tasks that work now, for a question to the person: by default those that reach a CPU, without the live values. */
    private List<Job> busy(boolean all) {
        return jobs.values().stream().filter(j -> !j.ended() && (all || j.operation.reaches() && !j.operation.live())).toList();
    }

    /** The identifiers of all tasks that did not end. */
    List<String> working() {
        lock.lock();
        try {
            return busy(true).stream().map(j -> j.id).toList();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Opens another site. The live values stop, and each plan that waits is dropped. A change that is being sent is never cut.
     *
     * @param next the site
     * @param stop whether to stop the tasks that work on a CPU
     * @param wait the longest time to wait for their end
     * @return the tasks that keep the site open, or an empty list when the site changed
     */
    List<String> open(OpenSite next, boolean stop, Duration wait) throws InterruptedException {
        List<Job> ending;
        lock.lock();
        try {
            List<Job> busy = busy(false);
            if (changing || !busy.isEmpty() && !stop) {
                return changing && busy.isEmpty() ? List.of("") : busy.stream().map(j -> j.id).toList();
            }
            changing = true;
            ending = jobs.values().stream().filter(j -> !j.ended() && j.operation.reaches()).toList();
        } finally {
            lock.unlock();
        }
        try {
            ending.forEach(j -> cancel(j.id));
            return take(next, ending, wait);
        } finally {
            settled();
        }
    }

    /** Waits for the end of the tasks, then takes the next site. It gives the tasks that still work. */
    private List<String> take(OpenSite next, List<Job> ending, Duration wait) throws InterruptedException {
        lock.lock();
        try {
            long left = wait.toNanos();
            while (!closed && left > 0 && ending.stream().anyMatch(j -> !j.ended())) {
                left = ends.awaitNanos(left);
            }
            List<String> still = ending.stream().filter(j -> !j.ended()).map(j -> j.id).toList();
            if (still.isEmpty() && !closed) {
                take(next);
            }
            return still;
        } finally {
            lock.unlock();
        }
    }

    /** The change of the site ended, well or not: tasks can start again. */
    private void settled() {
        lock.lock();
        try {
            changing = false;
            schedule();
        } finally {
            lock.unlock();
        }
    }

    /** Takes a new open site, drops the plans of the old one, and tells every page. The caller has the lock. */
    private void take(OpenSite next) {
        List.copyOf(plans.keySet()).forEach(this::forget);
        site = next.at(site.epoch() + 1);
        event(null, "site", site.json(), 1_000);
    }

    /** Changes the settings of this session for the open site, and tells every page. */
    void settings(Optional<String> timeout, boolean reports) {
        lock.lock();
        try {
            site = site.with(timeout, reports, "session");
            event(null, "site", site.json(), 1_000);
        } finally {
            lock.unlock();
        }
    }

    /** Reads the open site again after its profile changed. A plan that was made with the old profile does not count any more. */
    private void changed(Job j, int code) {
        if (code != 0 || !j.operation.name().startsWith("site-") || j.operation.name().equals("site-use")
                || !site.saved() || !j.prepared.args().getLast().equals(site.name())) {
            return;
        }
        try {
            OpenSite next = session.sites().open(site.name());
            take(next.with(site.timeout(), site.reports(), site.from()));
        } catch (RuntimeException e) {
            trace.accept("ui: the open site cannot be read again: " + Text.oneLine(String.valueOf(e.getMessage())));
        }
    }

    private static String key(OpenSite open, String cpu, Object port) {
        return open.key() + " " + (port == null ? "" : port) + " " + cpu;
    }

    /** The certificates that the person trusts in the open site, for a page that loads again. */
    List<Object> trusted() {
        lock.lock();
        try {
            List<Object> all = new ArrayList<>();
            trusted.forEach((k, sha256) -> {
                String[] words = k.split(" ", 3);
                if (words[0].equals(site.key())) {
                    all.add(Map.of("cpu", words[2], "port", words[1], "sha256", sha256));
                }
            });
            return all;
        } finally {
            lock.unlock();
        }
    }

    private Optional<String> certificate(OpenSite open, String cpu, Object port) {
        lock.lock();
        try {
            return Optional.ofNullable(trusted.get(key(open, cpu, port)));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Trusts the certificate that a job showed to the person, for its CPU and until the end of this run. It is stored nowhere. A CPU
     * with a certificate in the site profile keeps that one.
     *
     * @return whether the certificate is trusted now
     */
    boolean trust(Object id, Object sha256) {
        lock.lock();
        try {
            Job j = id instanceof String s ? jobs.get(s) : null;
            if (j == null || !j.operation.name().equals("plus-certificate") || j.result == null
                    || j.site.certified().contains(j.cpu)) {
                return false;
            }
            Object shown = JsonReader.readObject(j.result).get("sha256");
            if (shown == null || !shown.equals(sha256)) {
                return false;
            }
            trusted.put(key(j.site, j.cpu, j.port()), String.valueOf(shown));
            return true;
        } catch (JsonException e) {
            return false;
        } finally {
            lock.unlock();
        }
    }

    /** Marks a result that the person had to read as read. */
    boolean read(Object id) {
        lock.lock();
        try {
            Job j = id instanceof String s ? jobs.get(s) : null;
            if (j == null || !j.attention) {
                return false;
            }
            j.attention = false;
            state(j);
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Answers the question of a running command.
     *
     * @param id       the job
     * @param question the identifier of the question that the person saw
     * @param yes      the answer
     * @param name     the name of the CPU that the person typed, when the question needs it
     * @return why the answer does not count, or empty
     */
    Optional<String> answer(Object id, Object question, boolean yes, Object name) {
        lock.lock();
        try {
            Job j = id instanceof String s ? jobs.get(s) : null;
            if (j == null || j.asking == null || !j.asking.equals(question)) {
                return Optional.of("this question does not wait any more. Nothing was confirmed.");
            }
            if (yes && j.question.name() != null && !j.question.name().equals(name)) {
                return Optional.of("type the name of the CPU: " + j.question.name());
            }
            j.answer = yes;
            answers.signalAll();
            return Optional.empty();
        } finally {
            lock.unlock();
        }
    }

    /** Asks the person during a run, and waits. A stop, the end of the page and no answer all mean no. */
    private boolean ask(Job j, Question q) {
        lock.lock();
        try {
            j.question = q;
            j.asking = random();
            j.answer = null;
            state(j);
            long left = ANSWER_TTL.toNanos();
            while (j.answer == null && !j.stopped && !closed && left > 0) {
                left = answers.awaitNanos(left);
            }
            j.stopped |= closed; // The end of the page stops the command: it is not one that ended by itself.
            boolean yes = Boolean.TRUE.equals(j.answer) && !j.stopped;
            if (yes && q.kind() != Question.Kind.CERTIFICATE) {
                j.confirmed = true;
                j.agreed = q;
            }
            return yes;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            try {
                j.question = null;
                j.asking = null;
                state(j);
            } finally {
                lock.unlock();
            }
        }
    }

    /** Sends a plan that the person confirmed. Empty when the plan is unknown, used or expired: nothing is sent. */
    Optional<String> send(Object plan, Object epoch) {
        lock.lock();
        try {
            current(site, epoch);
            Plan p = plan instanceof String id ? plans.remove(id) : null;
            if (p == null || p.expires().isBefore(clock.instant())) {
                return Optional.empty();
            }
            close(p, Planned.SENT);
            return Optional.of(add(new Job(random(), p.job().operation, p.job().prepared, p, p.job().site)));
        } finally {
            lock.unlock();
        }
    }

    /** Takes the question from the job of a plan that is not open any more. */
    private void close(Plan p, Planned end) {
        p.job().plan = null;
        p.job().question = null;
        p.job().planned = end;
        state(p.job());
    }

    /** Forgets a plan. */
    void forget(String plan) {
        lock.lock();
        try {
            Plan p = plans.remove(plan);
            if (p != null) {
                close(p, Planned.DROPPED);
            }
        } finally {
            lock.unlock();
        }
    }

    private String add(Job job) {
        lock.lock();
        try {
            if (job.operation.reaches() && (changing || job.site.epoch() != site.epoch())) {
                throw new SiteException("the site changes now. Nothing was sent.");
            }
            if (closed || jobs.values().stream().filter(j -> j.state == State.WAITING).count() >= Limits.UI_WAITING) {
                throw new BusyException(Limits.UI_WAITING + " tasks wait already. Try again later. Nothing was sent.");
            }
            jobs.put(job.id, job);
            state(job);
            schedule();
            return job.id;
        } finally {
            lock.unlock();
        }
    }

    /** Starts each job that may run now, in the order of the requests. */
    private void schedule() {
        for (Job j : List.copyOf(jobs.values())) {
            if (j.state != State.WAITING || closed || changing && j.operation.reaches()) {
                continue;
            }
            List<Job> running = jobs.values().stream().filter(r -> r.state == State.RUNNING).toList();
            long same = running.stream().filter(r -> r.serves() == j.serves()).count();
            if (same >= (j.serves() ? Limits.UI_SERVERS : Limits.UI_JOBS)
                    || j.changes() && running.stream().anyMatch(Job::changes)
                    || j.cpu != null && running.stream().filter(r -> j.cpu.equals(r.cpu)).count() >= Limits.UI_JOBS_CPU) {
                continue;
            }
            j.state = State.RUNNING;
            j.started = clock.instant();
            j.thread = Thread.ofPlatform().daemon(true).name("s7-ui-job").unstarted(() -> run(j));
            state(j);
            j.thread.start();
        }
    }

    private Confirmer confirmer(Job j, AtomicReference<Question> asked, AtomicBoolean other) {
        if (j.sends != null) {
            return Confirmer.only(j.sends.question(), other);
        }
        boolean plans = j.operation.mode() == Operations.Mode.PLAN;
        return new Confirmer() {
            @Override
            public Optional<Boolean> ask(String question) {
                return ask(new Question(Question.Kind.ACTION, question, List.of(new Question.Item(j.cpu, question, null, null, null)),
                        null));
            }

            @Override
            public Optional<Boolean> ask(Question question) {
                if (plans) {
                    asked.set(question);
                    return Optional.of(false);
                }
                return Optional.of(Jobs.this.ask(j, question));
            }
        };
    }

    private void run(Job j) {
        boolean lines = j.operation.format() == Operations.Format.LINES;
        JobOutput out = lines ? new JobOutput(MAX_LINE, l -> line(j, l)) : new JobOutput(MAX_RESULT_CHARS, null);
        StringBuilder errors = new StringBuilder();
        JobOutput err = new JobOutput(MAX_ERROR, l -> {
            String text = files.hide(l);
            synchronized (errors) {
                if (errors.length() < MAX_ERROR) {
                    errors.append(errors.isEmpty() ? "" : "\n").append(text);
                }
            }
            event(j, "note", text, text.length());
        });
        AtomicReference<Question> asked = new AtomicReference<>();
        AtomicBoolean other = new AtomicBoolean();
        int code;
        try (PrintWriter o = new PrintWriter(out, true); PrintWriter e = new PrintWriter(err, true)) {
            code = stale(j) ? stale(e) : runner.run(j.site, j.prepared.args(), j.operation.change(), confirmer(j, asked, other), j.signal, o, e,
                    causes -> j.hints = causes.stream().filter(Jobs::cause).limit(MAX_CAUSES).toList());
        } catch (RuntimeException e) {
            trace.accept("ui: " + Text.oneLine(String.valueOf(e)));
            code = 1;
            errors.append("internal error: see the terminal of s7 ui");
        }
        String error;
        synchronized (errors) {
            error = errors.toString();
        }
        if (other.get()) {
            error = "not sent: the change is not the one that you confirmed (the value before, or the CPU, changed). Plan it "
                    + "again. Nothing was sent.";
        } else if (out.overflow()) {
            error = "the result is too large";
        }
        if (j.changes()) {
            trace.accept("ui: " + j.operation.name() + ": exit " + code);
        }
        List<SessionFiles.Item> written = new ArrayList<>();
        for (Path p : j.prepared.places()) {
            try {
                written.addAll(files.take(p));
            } catch (IOException e) {
                trace.accept("ui: a file of " + j.operation.name() + " is lost: " + Text.oneLine(String.valueOf(e.getMessage())));
            }
        }
        end(j, code, error, lines || out.overflow() || out.text().isBlank() ? null : result(j, out.text()), written, asked.get());
    }

    /** Whether the open site changed since the person confirmed this change, for example its profile gives another host now. */
    private boolean stale(Job j) {
        return j.sends != null && site().epoch() != j.site.epoch();
    }

    private static int stale(PrintWriter e) {
        e.println("not sent: the site changed after your confirmation. Plan the change again.");
        return NOTHING_SENT;
    }

    private String result(Job j, String text) {
        if (j.operation.format() == Operations.Format.TEXT) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("schema", "text");
            m.put("text", text);
            return Json.write(m, false);
        }
        String clean = files.hide(text);
        if (!LONG_NUMBER.matcher(clean).find()) {
            return clean;
        }
        try {
            return Json.write(exact(JsonReader.readObject(clean, RESULT_LIMITS)), true);
        } catch (JsonException e) {
            return clean;
        }
    }

    /** The same JSON value, with a text in place of each integer that a browser would change. */
    static Object exact(Object value) {
        return switch (value) {
            case Long n when n > EXACT || n < -EXACT -> n.toString();
            case java.math.BigInteger n -> n.toString();
            case List<?> l -> l.stream().map(Jobs::exact).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            case Map<?, ?> m -> {
                Map<Object, Object> copy = new LinkedHashMap<>();
                m.forEach((k, v) -> copy.put(k, exact(v)));
                yield copy;
            }
            case null, default -> value;
        };
    }

    /** The whole detail of a step that the person stopped, with its value before back. A value that is not back says more. */
    private static final Set<String> STOPPED = Set.of("the run was stopped", "not run: the run was stopped");

    /** Whether a person must read the result: a value, or a CPU, can be left as nobody wants it. */
    private static boolean attention(Job j) {
        boolean probe = j.operation.name().equals("probe-write");
        if (j.confirmed && j.operation.name().equals("undo")) {
            return j.code != 0; // The command tells no more: the page shows what the person confirmed.
        }
        if (!j.confirmed || !probe && !j.operation.name().equals("checkout")) {
            return false;
        }
        try {
            Map<String, Object> d = j.result == null ? Map.of() : JsonReader.readObject(j.result, RESULT_LIMITS);
            if (probe) {
                return !(d.get("report") instanceof Map<?, ?> r && r.get("notRestored") instanceof List<?> n && n.isEmpty()
                        && r.get("alarms") instanceof List<?> a && a.isEmpty());
            }
            return !(d.get("steps") instanceof List<?> steps) || steps.stream().anyMatch(s -> s instanceof Map<?, ?> m
                    && "error".equals(m.get("result")) && !STOPPED.contains(m.get("detail")));
        } catch (JsonException e) {
            return true;
        }
    }

    private void end(Job j, int code, String error, String result, List<SessionFiles.Item> written, Question question) {
        lock.lock();
        try {
            j.thread = null;
            j.ended = clock.instant();
            j.state = j.stopped ? State.CANCELLED : State.DONE;
            j.code = code;
            j.error = error.isEmpty() || j.stopped && !j.confirmed ? null : error;
            j.result = result;
            j.files = List.copyOf(written);
            j.attention = attention(j);
            changed(j, code);
            ends.signalAll();
            if (question != null && !j.stopped && j.site.epoch() == site.epoch()) {
                Instant now = clock.instant();
                plans.values().removeIf(p -> p.expires().isBefore(now));
                if (plans.size() >= MAX_PLANS) {
                    j.error = MAX_PLANS + " changes wait for a confirmation already. Nothing was sent.";
                    j.code = NOTHING_SENT;
                } else {
                    j.plan = random();
                    j.planned = Planned.ASKS;
                    j.question = question;
                    j.error = null;
                    plans.put(j.plan, new Plan(j, question, now.plus(PLAN_TTL)));
                }
            }
            tidy();
            state(j);
            schedule();
        } finally {
            lock.unlock();
        }
    }

    /** Forgets the oldest jobs that ended, over the limits of number and size. */
    private void tidy() {
        List<Job> ended = new ArrayList<>(jobs.values().stream().filter(j -> j.ended() && !j.attention).toList());
        long size = ended.stream().mapToLong(j -> j.result == null ? 0 : j.result.length()).sum();
        while (ended.size() > Limits.UI_ENDED || size > MAX_RESULTS && ended.size() > 1) {
            Job oldest = ended.remove(0);
            size -= oldest.result == null ? 0 : oldest.result.length();
            jobs.remove(oldest.id);
        }
    }

    private void line(Job j, String text) {
        try {
            event(j, "line", exact(JsonReader.readObject(text)), text.length());
        } catch (JsonException e) {
            event(j, "note", text, text.length());
        }
    }

    private void state(Job j) {
        event(j, "state", j.json(), 1_000);
    }

    private void event(Job j, String kind, Object data, int size) {
        lock.lock();
        try {
            if (j != null && !kind.equals("state") && (j.serves() || kind.equals("note"))) {
                j.log(data instanceof String s ? s : Json.write(data, false));
            }
            events.add(new Event(++last, j == null ? null : j.id, kind, data, size));
            eventSize += size;
            while (events.size() > Limits.UI_EVENTS || eventSize > Limits.UI_EVENT_CHARS && events.size() > 1) {
                eventSize -= events.remove().size();
            }
            news.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /**
     * The events after a number, as JSON. It waits for the first one.
     *
     * @param after the last number that the page has
     * @param wait  the longest time to wait
     */
    Map<String, Object> events(long after, Duration wait) throws InterruptedException {
        lock.lock();
        try {
            long left = wait.toNanos();
            while (last <= after && !closed && left > 0) {
                left = news.awaitNanos(left);
            }
            List<Object> list = new ArrayList<>();
            long to = Math.max(after, 0);
            for (Event e : events) {
                if (e.number() > after && list.size() < BATCH) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("number", e.number());
                    m.put("job", e.job());
                    m.put("kind", e.kind());
                    m.put("data", e.data());
                    list.add(m);
                    to = e.number();
                }
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("events", list);
            m.put("last", to);
            m.put("lost", !events.isEmpty() && events.element().number() > after + 1);
            return m;
        } finally {
            lock.unlock();
        }
    }

    /** The jobs, the oldest first, and the number of the last event. */
    Map<String, Object> list() {
        lock.lock();
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("jobs", jobs.values().stream().map(Job::json).toList());
            m.put("last", last);
            return m;
        } finally {
            lock.unlock();
        }
    }

    /** The last lines of a job. */
    Optional<List<String>> log(String id) {
        lock.lock();
        try {
            return Optional.ofNullable(jobs.get(id)).map(j -> List.copyOf(j.log));
        } finally {
            lock.unlock();
        }
    }

    /** The files that a job made. */
    List<SessionFiles.Item> files(String id) {
        lock.lock();
        try {
            return Optional.ofNullable(jobs.get(id)).map(j -> j.files).orElse(List.of());
        } finally {
            lock.unlock();
        }
    }

    /** The JSON document of a job that ended. */
    Optional<String> result(String id) {
        lock.lock();
        try {
            return Optional.ofNullable(jobs.get(id)).map(j -> j.result);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Stops a job. A question gets the answer no. A command that must finish its work, such as to put a value back, does so and ends. A
     * change that is being sent goes on: nobody could tell what the CPU did.
     *
     * @return whether the job stops
     */
    boolean cancel(Object id) {
        Job j;
        lock.lock();
        try {
            j = id instanceof String s ? jobs.get(s) : null;
            if (j == null || j.ended() || j.state == State.RUNNING && j.sends != null) {
                return false;
            }
            if (j.state == State.WAITING) {
                j.stopped = true;
                j.state = State.CANCELLED;
                j.ended = clock.instant();
                state(j);
                ends.signalAll();
                return true;
            }
            if (j.asking != null) {
                j.stopped = true;
                answers.signalAll();
            }
        } finally {
            lock.unlock();
        }
        // Without the lock: the command writes a line then, and its thread can hold its output and wait for the lock.
        boolean listens = j.signal.request();
        lock.lock();
        try {
            if (j.ended()) {
                return j.stopped;
            }
            if (!listens && j.confirmed && !j.stopped) {
                return false;
            }
            if (!listens && !j.stopped) {
                j.thread.interrupt();
            }
            j.stopped = true;
            state(j);
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Stops every job. A change that is being sent gets some time to end, so that its result comes to the audit trail, and a command
     * that puts values back gets the time that it asks for. Then they are interrupted.
     *
     * @param wait the longest time to wait for the others
     */
    void close(Duration wait) {
        List<Job> running;
        lock.lock();
        try {
            closed = true;
            running = jobs.values().stream().filter(j -> j.thread != null).toList();
            news.signalAll();
            answers.signalAll();
        } finally {
            lock.unlock();
        }
        running.forEach(j -> cancel(j.id));
        Duration most = running.stream().map(j -> j.signal.limit()).max(Duration::compareTo).filter(d -> d.compareTo(wait) > 0)
                .orElse(wait);
        List<Thread> threads;
        lock.lock();
        try {
            threads = running.stream().map(j -> j.thread).filter(java.util.Objects::nonNull).toList();
        } finally {
            lock.unlock();
        }
        long end = System.nanoTime() + most.toNanos();
        try {
            for (Thread t : threads) {
                TimeUnit.NANOSECONDS.timedJoin(t, Math.max(1, end - System.nanoTime()));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (threads.stream().anyMatch(Thread::isAlive)) {
            threads.forEach(Thread::interrupt);
            trace.accept("ui: a task did not end in " + most.toSeconds() + " s: interrupted");
        }
    }

    @Override
    public void close() {
        close(Duration.ofSeconds(UiServer.STOP_WAIT_SECONDS));
    }
}
