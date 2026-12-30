package com.monindo.protocol.s7comm.cli.ui;

import com.monindo.protocol.s7comm.cli.Confirmer;
import com.monindo.protocol.s7comm.cli.StopSignal;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.http.RequestTimeout;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.Inet6Address;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The HTTP server of {@code s7 ui}: the page and its API, on a loopback address only.
 *
 * <p>Each request needs the session cookie, which the address with the token of the start sets. The server refuses a
 * request whose {@code Host} is not its own address (DNS rebinding), a request that another site or another port starts, and a
 * POST whose {@code Origin} is not its own. The page names an operation of {@link Operations} and its arguments, and
 * {@link Jobs} runs the command: an operation that reads with the read-only lock on; a write in two steps, a plan that the
 * person confirms in the page, then the send of that plan only. Thread-safe.
 */
public final class UiServer implements AutoCloseable {

    /** The most octets of the body of a request. */
    public static final int MAX_BODY = 64 * 1024;
    /** The longest time that the stop waits for a change that is being sent, in seconds. */
    static final int STOP_WAIT_SECONDS = 10;
    /** How long a change of the site waits for the end of the tasks. */
    private static final Duration CHANGE_WAIT = Duration.ofSeconds(20);
    /** The longest wait of a request for events. */
    static final Duration FOLLOW = Duration.ofSeconds(20);
    /** The most requests for events at one time. The other threads answer the other requests. */
    static final int MAX_FOLLOWERS = 12;
    private static final int THREADS = 16;
    private static final String COOKIE = "s7-ui-";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CSP = "default-src 'none'; script-src 'self'; style-src 'self'%s; img-src 'self'; "
            + "connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
    private static final Pattern RESULT = Pattern.compile("/api/jobs/([0-9a-f]{32})/result");
    private static final Pattern LOG = Pattern.compile("/api/jobs/([0-9a-f]{32})/log");
    private static final Pattern ARCHIVE = Pattern.compile("/api/jobs/([0-9a-f]{32})/archive");
    private static final Pattern FILE = Pattern.compile("/api/files/([0-9a-f]{32})");
    /** What {@code encodeURIComponent} of a browser gives: it leaves {@code ! ~ * ' ( )} as they are. */
    private static final Pattern NAME = Pattern.compile("name=([A-Za-z0-9._%!~*'()-]{1,600})");
    private static final Pattern AFTER = Pattern.compile("after=([0-9]{1,18})");
    private static final String HTML = "text/html; charset=utf-8";
    private static final String JSON = "application/json; charset=utf-8";

    /** Runs one command of the CLI. */
    @FunctionalInterface
    public interface Runner {

        /**
         * Runs a command.
         *
         * @param args      the words of the command and its arguments
         * @param change    whether it can change a CPU. Without it, every change is refused
         * @param confirmer the answer to its question
         * @param stop      asks the command to stop
         * @param out       takes its standard output
         * @param err       takes its error output
         * @return its exit code
         */
        int run(List<String> args, boolean change, Confirmer confirmer, StopSignal stop, PrintWriter out, PrintWriter err);

        /**
         * Runs a command, and gives the likely causes of its failure. A runner that knows none leaves this method as it is.
         *
         * @param args      the words of the command and its arguments
         * @param change    whether it can change a CPU. Without it, every change is refused
         * @param confirmer the answer to its question
         * @param stop      asks the command to stop
         * @param out       takes its standard output
         * @param err       takes its error output
         * @param causes    takes the names of the likely causes of a failure
         * @return its exit code
         */
        default int run(List<String> args, boolean change, Confirmer confirmer, StopSignal stop, PrintWriter out, PrintWriter err,
                Consumer<List<String>> causes) {
            return run(args, change, confirmer, stop, out, err);
        }

        /**
         * Runs a command for a site. A runner that knows no site leaves this method as it is.
         *
         * @param site      the site of the task: its profile, and its lock
         * @param args      the words of the command and its arguments
         * @param change    whether it can change a CPU. Without it, every change is refused
         * @param confirmer the answer to its question
         * @param stop      asks the command to stop
         * @param out       takes its standard output
         * @param err       takes its error output
         * @param causes    takes the names of the likely causes of a failure
         * @return its exit code
         */
        default int run(OpenSite site, List<String> args, boolean change, Confirmer confirmer, StopSignal stop, PrintWriter out,
                PrintWriter err, Consumer<List<String>> causes) {
            return run(args, change, confirmer, stop, out, err, causes);
        }
    }

    private final HttpServer http;
    private final ExecutorService executor;
    private final Jobs jobs;
    private final Assets assets;
    private final UiSession session;
    private final SessionFiles files;
    private final Consumer<String> trace;
    private final String token = HexFormat.of().formatHex(random(32));
    private final String cookie;
    private final String self;
    private final Set<String> hosts;
    private final Set<String> origins;
    private final Semaphore followers = new Semaphore(MAX_FOLLOWERS);
    private final Memory memory;
    private final CountDownLatch quit = new CountDownLatch(1);
    /** When the last page asked for events, by the clock of the process. */
    private final AtomicLong seen = new AtomicLong(System.nanoTime());
    private final AtomicReference<Path> opener = new AtomicReference<>();

    private UiServer(HttpServer http, ExecutorService executor, Assets assets, Jobs jobs, UiSession session,
            SessionFiles files, Memory memory, Consumer<String> trace) {
        this.http = http;
        this.executor = executor;
        this.assets = assets;
        this.jobs = jobs;
        this.session = session;
        this.files = files;
        this.memory = memory;
        this.trace = trace;
        int port = http.getAddress().getPort();
        // A browser gives a cookie to every port of a host: the name keeps two pages apart.
        this.cookie = COOKIE + port;
        this.self = http.getAddress().getAddress() instanceof Inet6Address
                ? "[" + http.getAddress().getAddress().getHostAddress() + "]"
                : http.getAddress().getAddress().getHostAddress();
        this.hosts = Set.of(self + ":" + port, "localhost:" + port);
        this.origins = Set.of("http://" + self + ":" + port, "http://localhost:" + port);
    }

    /**
     * Starts the server.
     *
     * @param listen a loopback address and a TCP port, 0 for a free port
     * @param runner runs the commands
     * @param session what the start fixed for every operation
     * @param clock the clock of the plans
     * @param trace the trace lines
     * @return the server, which runs
     * @throws IOException if the port cannot be opened
     * @throws IllegalArgumentException if the address is not a loopback address
     */
    public static UiServer start(InetSocketAddress listen, Runner runner, UiSession session, Clock clock, Consumer<String> trace)
            throws IOException {
        if (!listen.getAddress().isLoopbackAddress()) {
            throw new IllegalArgumentException("the page listens on a loopback address only");
        }
        RequestTimeout.apply();
        Assets assets = new Assets();
        SessionFiles files = new SessionFiles(session.state(), Jobs::random);
        HttpServer http = HttpServer.create(listen, 16);
        ExecutorService executor = Executors.newFixedThreadPool(THREADS, r -> {
            Thread th = new Thread(r, "s7-ui");
            th.setDaemon(true);
            return th;
        });
        UiServer server = new UiServer(http, executor, assets, new Jobs(runner, session, files, clock, trace), session, files,
                new Memory(session.state(), clock, trace), trace);
        if (session.site().saved()) {
            server.memory.site(session.site().name());
        }
        http.createContext("/", server::handle);
        http.setExecutor(executor);
        http.start();
        return server;
    }

    /** The address to open in the browser, with the token of the session. */
    public URI url() {
        return URI.create("http://" + self + ":" + http.getAddress().getPort() + "/?token=" + token);
    }

    /**
     * Writes a private file, {@value Browser#FILE}, that leads a browser to the page. Its path holds no secret. The first
     * browser that comes with the token, or the end of the run, deletes it.
     *
     * @return the directory of the file
     * @throws IOException if the file cannot be written
     */
    public Path opener() throws IOException {
        Path dir = files.directory(Jobs.random());
        Path file = dir.resolve(Browser.FILE);
        SecureFiles.write(file, assets.enter(url().toString()));
        opener.set(file);
        return dir;
    }

    /** The address and port where the server listens. */
    public InetSocketAddress address() {
        return http.getAddress();
    }

    /**
     * Waits for the end of the run: the person quits in the page, the time is over, or no page is open for some time while no task
     * works.
     *
     * @param length the longest time
     * @param idle   how long to go on without a page, or empty for ever
     * @return why it ended, in words, or empty when the time is over
     * @throws InterruptedException if the thread is interrupted
     */
    public Optional<String> await(Duration length, Optional<Duration> idle) throws InterruptedException {
        long end = System.nanoTime() + length.toNanos();
        for (;;) {
            long left = end - System.nanoTime();
            if (left <= 0) {
                return Optional.empty();
            }
            if (idle.isPresent()) {
                if (followers.availablePermits() < MAX_FOLLOWERS || !jobs.working().isEmpty()) {
                    seen.set(System.nanoTime());
                }
                long quiet = idle.get().toNanos() - (System.nanoTime() - seen.get());
                if (quiet <= 0) {
                    return Optional.of("no page was open for the time of --idle");
                }
                left = Math.min(left, Math.min(quiet, TimeUnit.SECONDS.toNanos(1)));
            }
            if (quit.await(left, TimeUnit.NANOSECONDS)) {
                return Optional.of("a person quit in the page");
            }
        }
    }

    /**
     * Stops the server and its jobs. A change that is being sent gets {@value #STOP_WAIT_SECONDS} s to end, so that its result
     * comes to the audit trail; a command that puts values back gets the time that it asks for. The files of the run are deleted.
     */
    @Override
    public void close() {
        http.stop(0);
        jobs.close();
        executor.shutdownNow();
        try {
            files.close();
        } catch (IOException e) {
            trace.accept("ui: the files of this run are not deleted: " + Text.oneLine(String.valueOf(e.getMessage())));
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            try {
                answer(ex);
            } catch (RuntimeException e) {
                // Before the exchange closes, so that the page gets the status.
                trace.accept("ui: " + Text.oneLine(String.valueOf(e)));
                internalError(ex);
            }
        }
    }

    private void answer(HttpExchange ex) throws IOException {
        Headers h = ex.getResponseHeaders();
        h.set("Content-Security-Policy", CSP.formatted(""));
        h.set("X-Content-Type-Options", "nosniff");
        h.set("X-Frame-Options", "DENY");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Cache-Control", "no-store");
        h.set("Cross-Origin-Opener-Policy", "same-origin");
        h.set("Cross-Origin-Resource-Policy", "same-origin");
        String host = ex.getRequestHeaders().getFirst("Host");
        if (host == null || !hosts.contains(host)) {
            text(ex, 421, "This server answers only at its own address.");
            return;
        }
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getRawPath();
        String query = ex.getRequestURI().getRawQuery();
        if (method.equals("GET") && path.equals("/") && query != null && query.startsWith("token=")) {
            if (!same(query.substring("token=".length()), token)) {
                text(ex, 401, "The token is not valid. Open the address that s7 ui printed.");
                return;
            }
            h.set("Set-Cookie", cookie + "=" + token + "; Path=/; HttpOnly; SameSite=Strict");
            Path file = opener.getAndSet(null);
            if (file != null) {
                Files.deleteIfExists(file);
            }
            String from = ex.getRequestHeaders().getFirst("Sec-Fetch-Site");
            if (from != null && !from.equals("none")) {
                // The browser comes from the private file: after a redirect, it would not send the strict cookie.
                send(ex, 200, HTML, assets.enter("/").getBytes(StandardCharsets.UTF_8));
                return;
            }
            h.set("Location", "/");
            ex.sendResponseHeaders(303, -1);
            return;
        }
        String site = ex.getRequestHeaders().getFirst("Sec-Fetch-Site");
        if (site != null && !site.equals("same-origin") && !site.equals("none")) {
            text(ex, 403, "Requests of another site or of another port are refused.");
            return;
        }
        if (!authenticated(ex)) {
            if (method.equals("GET") && path.equals("/")) {
                String nonce = nonce(h);
                send(ex, 401, HTML, assets.refused(nonce));
                return;
            }
            text(ex, 401, "Open the address that s7 ui printed: it holds the token of the session.");
            return;
        }
        if (method.equals("GET")) {
            get(ex, path, query);
        } else if (method.equals("POST")) {
            post(ex, path);
        } else {
            h.set("Allow", "GET, POST");
            text(ex, 405, "Method not allowed.");
        }
    }

    /** Permits the style elements with a new random nonce, for this answer only. */
    private static String nonce(Headers h) {
        String nonce = HexFormat.of().formatHex(random(16));
        h.set("Content-Security-Policy", CSP.formatted(" 'nonce-" + nonce + "'"));
        return nonce;
    }

    private void get(HttpExchange ex, String path, String query) throws IOException {
        if (path.equals("/api/events")) {
            follow(ex, query);
            return;
        }
        Matcher result = RESULT.matcher(path);
        Matcher log = LOG.matcher(path);
        Matcher file = FILE.matcher(path);
        Matcher archive = ARCHIVE.matcher(path);
        if (query != null) {
            text(ex, 404, "Not found.");
        } else if (path.equals("/")) {
            String nonce = nonce(ex.getResponseHeaders());
            send(ex, 200, HTML, assets.index(nonce));
        } else if (path.equals("/api/info")) {
            info(ex);
        } else if (path.equals("/api/jobs")) {
            json(ex, 200, jobs.list());
        } else if (result.matches()) {
            Optional<String> r = jobs.result(result.group(1));
            if (r.isPresent()) {
                send(ex, 200, JSON, r.get().getBytes(StandardCharsets.UTF_8));
            } else {
                json(ex, 404, Map.of("error", "the result is not kept any more"));
            }
        } else if (log.matches()) {
            json(ex, 200, Map.of("lines", jobs.log(log.group(1)).orElse(List.of())));
        } else if (archive.matches()) {
            archive(ex, jobs.files(archive.group(1)).stream().filter(i -> Files.isRegularFile(i.path())).toList());
        } else if (file.matches()) {
            download(ex, files.find(file.group(1)));
        } else {
            Optional<Assets.File> f = assets.file(path);
            if (f.isPresent()) {
                send(ex, 200, f.get().type(), f.get().body());
            } else {
                text(ex, 404, "Not found.");
            }
        }
    }

    /** What a page needs at its load. */
    private void info(HttpExchange ex) throws IOException {
        Map<String, Object> m = session.json(jobs.site());
        m.put("trusted", jobs.trusted());
        m.put("memory", memory.json());
        json(ex, 200, m);
    }

    /** Opens another site, or none. */
    private void site(HttpExchange ex, Map<String, Object> request) throws IOException {
        Object name = request.get("name");
        if (name != null && !(name instanceof String s && session.sites().names().contains(s))) {
            json(ex, 400, Map.of("error", "there is no site profile of this name"));
            return;
        }
        List<String> tasks;
        try {
            tasks = jobs.open(session.sites().open((String) name), Boolean.TRUE.equals(request.get("stop")), CHANGE_WAIT);
        } catch (RuntimeException e) {
            json(ex, 400, Map.of("error", Text.oneLine(String.valueOf(e.getMessage())) + " The open site stays."));
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        if (!tasks.isEmpty()) {
            json(ex, 409, Map.of("error", "tasks work on a CPU of the open site", "tasks", tasks));
            return;
        }
        if (name != null) {
            memory.site((String) name);
        }
        json(ex, 200, jobs.site().json());
    }

    /** Changes the settings of this session. */
    private void settings(HttpExchange ex, Map<String, Object> request) throws IOException {
        try {
            jobs.settings(Optional.ofNullable(request.get("timeout")).map(t -> SiteProfile.timeout("timeout", String.valueOf(t))),
                    Boolean.TRUE.equals(request.get("anomalyReports")));
            json(ex, 200, jobs.site().json());
        } catch (IllegalArgumentException e) {
            json(ex, 400, Map.of("error", Text.oneLine(String.valueOf(e.getMessage()))));
        }
    }

    /** Keeps a choice of the person from one start to the next. */
    private void remember(HttpExchange ex, Map<String, Object> request) throws IOException {
        boolean kept = !request.isEmpty();
        for (Map.Entry<String, Object> e : request.entrySet()) {
            kept &= switch (e.getKey()) {
                case "forget" -> {
                    memory.forget();
                    yield true;
                }
                case "place" -> memory.place(jobs.site().name(), e.getValue());
                case "device" -> memory.device(e.getValue());
                default -> memory.set(e.getKey(), e.getValue());
            };
        }
        json(ex, kept ? 200 : 400, kept ? Map.of("kept", true) : Map.of("error", "not a choice that the page keeps"));
    }

    /** Ends the program, when no task works or the person accepts that it stops. */
    private void quit(HttpExchange ex, Map<String, Object> request) throws IOException {
        List<String> tasks = jobs.working();
        if (!tasks.isEmpty() && !Boolean.TRUE.equals(request.get("stop"))) {
            json(ex, 409, Map.of("error", "tasks work", "tasks", tasks));
            return;
        }
        json(ex, 200, Map.of("quit", true));
        quit.countDown();
    }

    /** A file of the run. The browser saves it, and never shows it as a page. */
    private static void download(HttpExchange ex, Optional<SessionFiles.Item> item) throws IOException {
        if (item.isEmpty() || !Files.isRegularFile(item.get().path())) {
            text(ex, 404, "The file is not kept any more.");
            return;
        }
        ex.getResponseHeaders().set("Content-Type", "application/octet-stream");
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + item.get().name() + "\"");
        long size = Files.size(item.get().path());
        ex.sendResponseHeaders(200, size == 0 ? -1 : size);
        if (size > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                Files.copy(item.get().path(), out);
            }
        }
    }

    /** The files of one task in one archive, each with another name. */
    private static void archive(HttpExchange ex, List<SessionFiles.Item> items) throws IOException {
        if (items.isEmpty()) {
            text(ex, 404, "The files are not kept any more.");
            return;
        }
        ex.getResponseHeaders().set("Content-Type", "application/octet-stream");
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"files.zip\"");
        ex.sendResponseHeaders(200, 0);
        Set<String> names = new HashSet<>();
        try (ZipOutputStream zip = new ZipOutputStream(ex.getResponseBody())) {
            for (SessionFiles.Item i : items) {
                String name = i.name();
                for (int n = 2; !names.add(name); n++) {
                    name = n + "-" + i.name();
                }
                zip.putNextEntry(new ZipEntry(name));
                Files.copy(i.path(), zip);
                zip.closeEntry();
            }
        }
    }

    /** Takes a file from the browser into the private directory of the run. */
    private void upload(HttpExchange ex) throws IOException {
        Matcher name = NAME.matcher(String.valueOf(ex.getRequestURI().getRawQuery()));
        if (!name.matches()) {
            json(ex, 400, Map.of("error", "give name=NAME"));
            return;
        }
        try {
            json(ex, 200, files.upload(URLDecoder.decode(name.group(1), StandardCharsets.UTF_8), ex.getRequestBody()).json());
        } catch (SessionFiles.TooLargeException e) {
            json(ex, 413, Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            json(ex, 400, Map.of("error", "the name is not valid"));
        }
    }

    /** Waits for the next events. */
    private void follow(HttpExchange ex, String query) throws IOException {
        Matcher after = AFTER.matcher(query == null ? "" : query);
        if (!after.matches()) {
            json(ex, 400, Map.of("error", "give after=NUMBER"));
            return;
        }
        if (!followers.tryAcquire()) {
            json(ex, 429, Map.of("error", MAX_FOLLOWERS + " pages follow the tasks already: close some"));
            return;
        }
        Map<String, Object> events;
        try {
            events = jobs.events(Long.parseLong(after.group(1)), FOLLOW);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } finally {
            seen.set(System.nanoTime());
            followers.release();
        }
        json(ex, 200, events);
    }

    /** A request that can lead to a change: it must come from this page. */
    private void post(HttpExchange ex, String path) throws IOException {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (origin == null || !origins.contains(origin)) {
            text(ex, 403, "Cross-site requests are refused.");
            return;
        }
        String type = ex.getRequestHeaders().getFirst("Content-Type");
        if (path.equals("/api/files")) {
            // A form of another site cannot send this type without a question of the browser.
            if (type == null || !type.equals("application/octet-stream")) {
                text(ex, 415, "Send the octets of the file.");
                return;
            }
            upload(ex);
            return;
        }
        if (type == null || !type.startsWith("application/json")) {
            text(ex, 415, "Send JSON.");
            return;
        }
        byte[] body = ex.getRequestBody().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) {
            text(ex, 413, "The request is over " + MAX_BODY + " octets.");
            return;
        }
        Map<String, Object> request;
        try {
            request = JsonReader.readObject(new String(body, StandardCharsets.UTF_8));
        } catch (JsonException e) {
            json(ex, 400, Map.of("error", "the request is not JSON: " + e.getMessage()));
            return;
        }
        switch (path) {
            case "/api/jobs" -> start(ex, request);
            case "/api/cancel" -> {
                if (request.get("plan") instanceof String id) {
                    jobs.forget(id);
                    json(ex, 200, Map.of("cancelled", true));
                } else {
                    json(ex, 200, Map.of("cancelled", jobs.cancel(request.get("job"))));
                }
            }
            case "/api/answer" -> {
                Optional<String> why = jobs.answer(request.get("job"), request.get("question"),
                        Boolean.TRUE.equals(request.get("yes")), request.get("name"));
                json(ex, why.isEmpty() ? 200 : 409, why.isEmpty() ? Map.of("answered", true) : Map.of("error", why.get()));
            }
            case "/api/trust" -> {
                boolean trusted = jobs.trust(request.get("job"), request.get("sha256"));
                json(ex, trusted ? 200 : 409, trusted ? Map.of("trusted", true) : Map.of("error", "not trusted: read the "
                        + "certificate again. A CPU with a certificate in the site profile keeps that one."));
            }
            case "/api/site" -> site(ex, request);
            case "/api/session" -> settings(ex, request);
            case "/api/memory" -> remember(ex, request);
            case "/api/quit" -> quit(ex, request);
            case "/api/read" -> json(ex, 200, Map.of("read", jobs.read(request.get("job"))));
            default -> text(ex, 404, "Not found.");
        }
    }

    /** Starts an operation, or sends a plan. */
    private void start(HttpExchange ex, Map<String, Object> request) throws IOException {
        try {
            if (request.containsKey("plan")) {
                Optional<String> job = jobs.send(request.get("plan"), request.get("site"));
                if (job.isEmpty()) {
                    json(ex, 410, Map.of("error", "the plan is unknown, used or expired (after " + Jobs.PLAN_TTL.toMinutes()
                            + " min): plan the change again. Nothing was sent."));
                } else {
                    json(ex, 200, Map.of("job", job.get()));
                }
                return;
            }
            Optional<Operations.Operation> operation = Operations.find(request.get("operation"));
            if (operation.isEmpty()) {
                json(ex, 400, Map.of("error", "unknown task"));
                return;
            }
            json(ex, 200, Map.of("job", jobs.start(operation.get(), request.get("arguments"), request.get("site"))));
        } catch (IllegalArgumentException e) {
            json(ex, 400, Map.of("error", "invalid arguments: " + e.getMessage()));
        } catch (Jobs.SiteException e) {
            json(ex, 409, Map.of("error", e.getMessage()));
        } catch (Jobs.BusyException e) {
            json(ex, 429, Map.of("error", e.getMessage()));
        }
    }

    /** Answers 500, when the answer has not started. */
    private void internalError(HttpExchange ex) {
        try {
            text(ex, 500, "Internal error.");
        } catch (IOException | RuntimeException e) {
            trace.accept("ui: the answer had started: " + Text.oneLine(String.valueOf(e)));
        }
    }

    private boolean authenticated(HttpExchange ex) {
        List<String> cookies = ex.getRequestHeaders().get("Cookie");
        if (cookies == null) {
            return false;
        }
        for (String header : cookies) {
            for (String c : header.split(";")) {
                String t = c.strip();
                if (t.startsWith(cookie + "=") && same(t.substring(cookie.length() + 1), token)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean same(String given, String expected) {
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.US_ASCII),
                expected.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    private static void json(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, JSON, Json.write(body, false).getBytes(StandardCharsets.UTF_8));
    }

    private static void text(HttpExchange ex, int status, String body) throws IOException {
        send(ex, status, "text/plain; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }
}
