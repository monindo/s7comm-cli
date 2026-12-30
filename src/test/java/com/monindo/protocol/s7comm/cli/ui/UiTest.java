package com.monindo.protocol.s7comm.cli.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.cli.Main;
import com.monindo.protocol.s7comm.cli.TestCpu;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedReader;
import java.io.PipedWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** {@code s7 ui}: its guards and its API, as a browser uses them. */
@Timeout(90)
class UiTest {

    @TempDir
    private Path dir;

    private TestCpu cpu;
    private final HttpClient http = HttpClient.newHttpClient();
    private Thread server;
    private String base;
    private String token;
    private String cookie;

    @BeforeEach
    void start() throws IOException {
        cpu = new TestCpu(dir);
    }

    @AfterEach
    void stop() throws InterruptedException {
        if (server != null) {
            server.interrupt();
            server.join(30_000);
        }
        http.close();
        cpu.close();
    }

    private void ui(String... globals) throws Exception {
        ui(d -> false, new StringWriter(), globals);
    }

    private void ui(Predicate<Path> browser, StringWriter err, String... globals) throws Exception {
        PipedWriter out = new PipedWriter();
        BufferedReader from = new BufferedReader(new PipedReader(out, 1 << 16));
        CompletableFuture<Integer> code = new CompletableFuture<>();
        String[] args = java.util.stream.Stream.concat(java.util.stream.Stream.of("ui", "--for", "60s"),
                java.util.Arrays.stream(globals)).toArray(String[]::new);
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(err, true);
        server = Thread.ofPlatform().start(() -> code.complete(Main.run(cpu.console(o, e,
                InputStream.nullInputStream()).withBrowser(browser), o, e, args)));
        URI url = URI.create(from.readLine());
        base = "http://127.0.0.1:" + url.getPort();
        token = url.getQuery().substring("token=".length());
        HttpResponse<String> first = send(HttpRequest.newBuilder(URI.create(base + "/?token=" + token)));
        assertThat(first.statusCode()).isEqualTo(303);
        cookie = first.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return http.send(request.build(), BodyHandlers.ofString());
    }

    private HttpRequest.Builder page(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).header("Cookie", cookie);
    }

    private HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
        return send(page(path).header("Origin", base).header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(body)));
    }

    private Map<String, Object> api(String path, String body) throws Exception {
        HttpResponse<String> r = post(path, body);
        return JsonReader.readObject(r.body());
    }

    /** Waits for the end of a job, and gives it. */
    private Map<String, Object> ended(Object job) throws Exception {
        long last = 0;
        while (true) {
            Map<String, Object> d = JsonReader.readObject(send(page("/api/events?after=" + last)).body());
            for (Object e : (List<?>) d.get("events")) {
                Map<?, ?> m = (Map<?, ?>) e;
                if (job.equals(m.get("job")) && m.get("kind").equals("state")) {
                    Map<String, Object> state = object(m.get("data"));
                    if (List.of("done", "cancelled").contains(state.get("state"))) {
                        return state;
                    }
                }
            }
            last = (Long) d.get("last");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object o) {
        return (Map<String, Object>) o;
    }

    private Map<String, Object> job(String operation, String arguments) throws Exception {
        return ended(api("/api/jobs", "{\"operation\":\"" + operation + "\",\"site\":1,\"arguments\":" + arguments + "}").get("job"));
    }

    private String result(String operation, String arguments) throws Exception {
        return send(page("/api/jobs/" + job(operation, arguments).get("job") + "/result")).body();
    }

    private static String plan(Map<String, Object> job) {
        return "{\"site\":1,\"plan\":\"" + job.get("plan") + "\"}";
    }

    @Test
    void theGuardsRefuseEveryOtherRequest() throws Exception {
        ui();
        HttpResponse<String> refused = send(HttpRequest.newBuilder(URI.create(base + "/")));
        assertThat(refused.statusCode()).isEqualTo(401);
        assertThat(refused.body()).contains("<b>Monindo</b> s7", "no key").doesNotContain("src=", "href=", "@");
        assertThat(send(HttpRequest.newBuilder(URI.create(base + "/api/jobs"))).statusCode()).isEqualTo(401);
        assertThat(send(HttpRequest.newBuilder(URI.create(base + "/app.js"))).statusCode()).isEqualTo(401);
        assertThat(send(HttpRequest.newBuilder(URI.create(base + "/?token=00"))).statusCode()).isEqualTo(401);
        for (String file : Assets.FILES) {
            assertThat(send(page("/" + file)).statusCode()).as(file).isEqualTo(200);
        }
        assertThat(send(page("/icon.svg")).body()).startsWith("<svg").doesNotContain("@");
        assertThat(send(page("/api/info")).statusCode()).isEqualTo(200);
        for (String path : List.of("/other", "/index.html", "/refused.html", "/?x=1", "/vendor/", "/../brand.json", "/api/jobs/00/result")) {
            assertThat(send(page(path)).statusCode()).as(path).isEqualTo(404);
        }
        assertThat(send(page("/api/jobs").DELETE()).statusCode()).isEqualTo(405);
        assertThat(send(page("/api/jobs").header("Origin", "http://example.com")
                .header("Content-Type", "application/json").POST(BodyPublishers.ofString("{}"))).statusCode())
                .isEqualTo(403);
        assertThat(send(page("/api/jobs").header("Content-Type", "application/json").POST(BodyPublishers.ofString("{}")))
                .statusCode()).isEqualTo(403);
        for (String site : List.of("cross-site", "same-site")) { // Another port of this computer is the same site.
            assertThat(send(page("/api/jobs").header("Sec-Fetch-Site", site)).statusCode()).isEqualTo(403);
        }
        assertThat(send(page("/").header("Sec-Fetch-Site", "none")).statusCode()).isEqualTo(200);
        assertThat(send(page("/api/jobs").header("Origin", base).header("Content-Type", "text/plain")
                .POST(BodyPublishers.ofString("{}"))).statusCode()).isEqualTo(415);
        assertThat(post("/api/jobs", "nonsense").statusCode()).isEqualTo(400);
        assertThat(post("/api/jobs", "x".repeat(70_000)).statusCode()).isEqualTo(413);
        assertThat(post("/api/nothing", "{}").statusCode()).isEqualTo(404);
        assertThat(post("/api/jobs", "{\"operation\":\"mcp\"}").statusCode()).isEqualTo(400);
        assertThat(post("/api/jobs", "{\"operation\":\"read\",\"arguments\":{}}").statusCode()).isEqualTo(400);
        assertThat(post("/api/jobs", "{\"operation\":\"read\",\"arguments\":{\"cpu\":\"x\",\"addresses\":[\"y\"],\"yes\":true}}")
                .statusCode()).isEqualTo(400);
        assertThat(send(page("/api/events")).statusCode()).isEqualTo(400);
        // A request for another host name, as a DNS rebinding sends it.
        try (Socket s = new Socket("127.0.0.1", URI.create(base).getPort())) {
            s.getOutputStream().write("GET / HTTP/1.1\r\nHost: attacker.example\r\nConnection: close\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            assertThat(new String(s.getInputStream().readAllBytes(), StandardCharsets.US_ASCII)).contains(" 421 ");
        }
    }

    @Test
    void eachLoadOfThePageHasItsNonce() throws Exception {
        ui();
        java.util.Set<String> nonces = new java.util.HashSet<>();
        for (int i = 0; i < 3; i++) {
            HttpResponse<String> index = send(page("/"));
            String policy = index.headers().firstValue("Content-Security-Policy").orElseThrow();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("style-src 'self' 'nonce-([0-9a-f]{32})';").matcher(policy);
            assertThat(m.find()).isTrue();
            assertThat(index.body()).contains("content=\"" + m.group(1) + "\"");
            assertThat(policy).contains("default-src 'none'; script-src 'self';").doesNotContain("unsafe");
            nonces.add(m.group(1));
        }
        assertThat(nonces).hasSize(3);
        assertThat(send(page("/app.js")).headers().firstValue("Content-Security-Policy").orElseThrow()).doesNotContain("nonce");
    }

    @Test
    void anOperationReadsAndAWriteNeedsItsPlan() throws Exception {
        cpu.profile("");
        ui("--site", "lab");
        assertThat(send(page("/api/info")).body()).contains("\"site\":\"lab\"");
        assertThat(result("site", "{}")).contains("press", "counter");
        assertThat(result("info", "{\"cpu\":\"press\"}")).contains("RUN");
        assertThat(job("info", "{\"cpu\":\"press\"}")).containsEntry("command", "s7 info --site=lab -- press");
        String write = "{\"cpu\":\"press\",\"address\":\"counter\",\"values\":[\"%s\"]}";
        Map<String, Object> planned = job("write", write.formatted("21"));
        assertThat(String.valueOf(planned.get("question"))).contains("DB1.DBW0:INT", "value 21", "before 7", "press");
        assertThat(cpu.counter()).isEqualTo(7);
        assertThat(ended(api("/api/jobs", plan(planned)).get("job"))).containsEntry("code", 0L).containsEntry("sends", true);
        assertThat(cpu.counter()).isEqualTo(21);
        assertThat(post("/api/jobs", plan(planned)).statusCode()).isEqualTo(410);

        planned = job("write", write.formatted("22"));
        assertThat(cpu.cpu("write", "DB1.DBW0:INT", "30", "--yes").code()).isZero();
        assertThat((String) ended(api("/api/jobs", plan(planned)).get("job")).get("error")).contains("not sent");
        assertThat(cpu.counter()).isEqualTo(30);

        planned = job("write", write.formatted("23"));
        assertThat(post("/api/cancel", plan(planned)).statusCode()).isEqualTo(200);
        assertThat(post("/api/jobs", plan(planned)).statusCode()).isEqualTo(410);
        Map<String, Object> wrong = job("write", write.formatted("x"));
        assertThat(wrong.get("plan")).isNull();
        assertThat(wrong.get("error")).isNotNull();
        assertThat(cpu.audit()).content().contains("\"via\":\"ui\"");
    }

    @Test
    void liveValuesComeUntilTheStopAndAPageThatLoadsAgainGetsThem() throws Exception {
        cpu.profile("");
        ui("--site", "lab");
        Object live = api("/api/jobs", "{\"operation\":\"watch\",\"site\":1,\"arguments\":{\"cpu\":\"press\",\"addresses\":[\"counter\"],"
                + "\"interval\":\"50ms\"}}").get("job");
        long last = 0;
        List<Object> values = new java.util.ArrayList<>();
        while (values.size() < 2) {
            Map<String, Object> d = JsonReader.readObject(send(page("/api/events?after=" + last)).body());
            last = (Long) d.get("last");
            for (Object e : (List<?>) d.get("events")) {
                if ("line".equals(object(e).get("kind"))) {
                    values.add(object(object(e).get("data")).get("value"));
                    cpu.memory.set("DB1.DBW0:INT", com.monindo.protocol.s7comm.S7Value.int16(8));
                }
            }
        }
        assertThat(values).containsExactly(7L, 8L);
        // Reads go on during the live values.
        assertThat(result("read", "{\"cpu\":\"press\",\"addresses\":[\"counter\"]}")).contains("\"value\": 8");
        assertThat(api("/api/cancel", "{\"job\":\"" + live + "\"}")).containsEntry("cancelled", true);
        assertThat(ended(live)).containsEntry("state", "cancelled");
        assertThat(api("/api/cancel", "{\"job\":\"" + live + "\"}")).containsEntry("cancelled", false);
        assertThat(send(page("/api/events?after=0")).body()).contains("\"kind\":\"line\"", "\"lost\":false");
        assertThat(send(page("/api/jobs")).body()).contains(String.valueOf(live));
    }

    @Test
    void anOperationKnowsVariablesByName() throws Exception {
        SymbolMemory memory = SymbolMemory.builder().dataBlock(1, "Tank", b -> b.variable("count", S7Type.INT)
                .variable("level", S7Type.REAL)).build();
        try (S7PlusServer plus = S7PlusServer.builder(new InetSocketAddress("127.0.0.1", 0)).memory(memory)
                .policy(AccessPolicy.builder().allowDataBlock(1).build()).build()) {
            plus.start();
            cpu.plusProfile(plus.address().getPort(), plus.certificateSha256());
            ui("--site", "lab");
            assertThat(result("site", "{}")).contains("\"byName\": true");
            assertThat(result("plus-info", "{\"cpu\":\"tank\"}")).contains("RUN");
            assertThat(result("plus-symbols", "{\"cpu\":\"tank\"}")).contains("Tank.level");
            assertThat(result("plus-read", "{\"cpu\":\"tank\",\"names\":[\"count\"]}")).contains("\"value\": 0");
            Map<String, Object> planned = job("plus-write", "{\"cpu\":\"tank\",\"name\":\"count\",\"values\":[\"6\"]}");
            assertThat(String.valueOf(planned.get("question"))).contains("Tank.count", "value 6", "before 0");
            assertThat(memory.get("Tank.count").asLong()).isZero();
            assertThat(ended(api("/api/jobs", plan(planned)).get("job"))).containsEntry("code", 0L);
            assertThat(memory.get("Tank.count").asLong()).isEqualTo(6);
        }
    }

    @Test
    void aReadOnlyRunPlansNothing() throws Exception {
        cpu.profile("");
        ui("--site", "lab", "--read-only");
        Map<String, Object> planned = job("write", "{\"cpu\":\"press\",\"address\":\"counter\",\"values\":[\"1\"]}");
        assertThat(planned).containsEntry("plan", null).containsEntry("code", 5L);
        assertThat(cpu.counter()).isEqualTo(7);
    }

    @Test
    void takesAFileWhoseNameHasTheCharactersThatABrowserLeavesInAnAddress() throws Exception {
        ui();
        // A browser escapes neither ! ~ * ' ( ) nor the letters: a copy of a file is often "plan (1).json".
        HttpResponse<String> taken = send(page("/api/files?name=plan%20(1)!~*'.json").header("Origin", base)
                .header("Content-Type", "application/octet-stream").POST(BodyPublishers.ofString("{}")));
        assertThat(taken.statusCode()).as(taken.body()).isEqualTo(200);
        assertThat(JsonReader.readObject(taken.body())).containsEntry("name", "plan__1_____.json").containsEntry("size", 2L);
        HttpResponse<String> refused = send(page("/api/files?name=a/b").header("Origin", base)
                .header("Content-Type", "application/octet-stream").POST(BodyPublishers.ofString("{}")));
        assertThat(refused.statusCode()).isEqualTo(400);
    }

    @Test
    void theOptionsAreChecked() {
        assertThat(cpu.run("ui", "--port", "70000").code()).isEqualTo(2);
        assertThat(cpu.run("ui", "--for", "x").code()).isEqualTo(2);
        assertThat(cpu.run("ui", "--port", Integer.toString(cpu.port()), "--for", "1s").code()).isEqualTo(1);
        assertThat(cpu.run("ui", "--for", "10ms").out()).startsWith("http://127.0.0.1:");
    }

    @Test
    void aDefectEndsItsOperationAndTheServerGoesOn() throws Exception {
        List<String> trace = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (UiServer ui = UiServer.start(new InetSocketAddress("127.0.0.1", 0), (args, change, confirmer, stop, out, err) -> {
            throw new IllegalStateException("secret detail");
        }, UiSession.plain("1", dir), java.time.Clock.systemUTC(), trace::add)) {
            base = "http://127.0.0.1:" + ui.address().getPort();
            cookie = send(HttpRequest.newBuilder(ui.url())).headers().firstValue("Set-Cookie").orElseThrow()
                    .split(";")[0];
            Map<String, Object> j = job("info", "{\"cpu\":\"127.0.0.1\"}");
            assertThat(j).containsEntry("code", 1L);
            assertThat(j.toString()).contains("internal error").doesNotContain("secret");
            assertThat(trace).anyMatch(l -> l.contains("secret detail"));
            assertThat(send(page("/api/info")).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void anAddressOfTheNetworkIsRefused() {
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> UiServer.start(new InetSocketAddress("0.0.0.0", 0),
                (args, change, confirmer, stop, out, err) -> 0, UiSession.plain("1", dir), java.time.Clock.systemUTC(),
                l -> { }))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theBrowserGetsAPrivateFileAndNotTheKey() throws Exception {
        CompletableFuture<Path> given = new CompletableFuture<>();
        CompletableFuture<String> content = new CompletableFuture<>();
        StringWriter err = new StringWriter();
        ui(d -> {
            try {
                content.complete(Files.readString(d.resolve("open.html")));
            } catch (IOException e) {
                content.completeExceptionally(e);
            }
            return given.complete(d);
        }, err, "--open");
        assertThat(content.get(10, TimeUnit.SECONDS)).contains("0;url=" + base + "/?token=" + token).doesNotContain("@");
        Path directory = given.get(10, TimeUnit.SECONDS);
        assertThat(directory.toString()).doesNotContain(token);

        // A browser that comes from a local file: a redirect would lose the strict cookie.
        HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/?token=" + token))
                .header("Sec-Fetch-Site", "cross-site"));
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.headers().firstValue("Set-Cookie").orElseThrow()).contains("SameSite=Strict");
        assertThat(r.body()).contains("0;url=/\"").doesNotContain(token);
        assertThat(directory.resolve("open.html")).doesNotExist();
        assertThat(err.toString()).doesNotContain("cannot be started");
        assertThat(send(HttpRequest.newBuilder(URI.create(base + "/?token=0")).header("Sec-Fetch-Site", "cross-site"))
                .statusCode()).isEqualTo(401);
    }

    @Test
    void aBrowserThatDoesNotStartLeavesThePage() throws Exception {
        StringWriter err = new StringWriter();
        ui(d -> false, err, "--open");
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!err.toString().contains("Open the address yourself") && System.nanoTime() < end) {
            Thread.sleep(10);
        }
        assertThat(err.toString()).contains("the browser cannot be started. Open the address yourself.");
        assertThat(send(page("/")).statusCode()).isEqualTo(200);
    }

    @Test
    void theProgramOfTheBrowserIsFixed() {
        assertThat(Browser.program("Mac OS X", dir).command()).containsExactly("/usr/bin/open", "open.html");
        assertThat(Browser.program("Windows 11", dir).command()).containsExactly("rundll32", "url.dll,FileProtocolHandler",
                "open.html");
        ProcessBuilder linux = Browser.program("Linux", dir);
        assertThat(linux.command()).containsExactly("xdg-open", "open.html");
        assertThat(linux.directory()).isEqualTo(dir.toFile());
        assertThat(linux.environment()).doesNotContainKey("S7_PASSWORD");
    }

    private static final String TASK = "{\"operation\":\"%s\",\"site\":%d,\"arguments\":%s}";

    /** Makes a site with the test CPU under the name {@code press}. */
    private void site(String name, String more) throws IOException {
        cpu.profile(more);
        Path sites = dir.resolve("config").resolve("sites");
        Files.move(sites.resolve("lab.json"), sites.resolve(name + ".json"));
    }

    private Object info(String key) throws Exception {
        return JsonReader.readObject(send(page("/api/info")).body()).get(key);
    }

    @Test
    void thePersonChoosesTheSiteAndTheLockOfTheStartStays() throws Exception {
        site("a", "");
        site("b", ", \"readOnly\": true, \"description\": \"Hall 2\", \"timeout\": \"4s\"");
        ui("--timeout", "2s");
        assertThat(info("chosen")).isEqualTo(false);
        assertThat(post("/api/jobs", TASK.formatted("info", 1, "{\"cpu\":\"press\"}")).statusCode()).isEqualTo(409);
        assertThat(info("timeout").toString()).contains("2s", "start");

        assertThat(post("/api/site", "{\"name\":\"none\"}").statusCode()).isEqualTo(400);
        assertThat(post("/api/site", "{\"name\":\"../a\"}").statusCode()).isEqualTo(400);
        assertThat(api("/api/site", "{\"name\":\"a\"}")).containsEntry("site", "a").containsEntry("epoch", 2L).containsEntry("readOnly", null);
        String write = "{\"cpu\":\"press\",\"address\":\"counter\",\"values\":[\"9\"]}";
        Map<String, Object> planned = ended(api("/api/jobs", TASK.formatted("write", 2, write)).get("job"));
        assertThat(planned.get("site")).isEqualTo("a");
        assertThat(planned.get("plan")).isNotNull();

        // The plan of the first site ends with it, and the profile of the second one applies: its lock, and its time.
        assertThat(api("/api/site", "{\"name\":\"b\"}").get("readOnly")).asString().contains("read-only");
        assertThat(info("description")).isEqualTo("Hall 2");
        assertThat(info("timeout").toString()).contains("4s", "profile");
        assertThat(post("/api/jobs", "{\"site\":3,\"plan\":\"" + planned.get("plan") + "\"}").statusCode()).isEqualTo(410);
        assertThat(post("/api/jobs", "{\"site\":2,\"plan\":\"" + planned.get("plan") + "\"}").statusCode()).isEqualTo(409);
        assertThat(ended(api("/api/jobs", TASK.formatted("write", 3, write)).get("job")).get("error")).asString().contains("read-only");
        assertThat(cpu.counter()).isEqualTo(7);

        // The last sites are in the memory, and the audit trail names the site of a change.
        assertThat(info("memory").toString()).contains("lastSite=b", "site=a");
        api("/api/site", "{\"name\":\"a\"}");
        planned = ended(api("/api/jobs", TASK.formatted("write", 4, write)).get("job"));
        ended(api("/api/jobs", "{\"site\":4,\"plan\":\"" + planned.get("plan") + "\"}").get("job"));
        assertThat(cpu.counter()).isEqualTo(9);
        assertThat(Files.readString(cpu.audit())).contains("\"site\":\"a\"");
    }

    @Test
    void theLockOfTheStartHoldsForEachSite() throws Exception {
        site("a", "");
        ui("--read-only");
        assertThat(api("/api/site", "{\"name\":\"a\"}").get("readOnly")).asString().contains("--read-only");
        assertThat(api("/api/site", "{}").get("readOnly")).asString().contains("--read-only");
    }

    @Test
    void thePageChangesAProfileAfterAQuestionOnly() throws Exception {
        cpu.profile("");
        ui("--site", "lab");
        Object id = api("/api/jobs", TASK.formatted("site-set", 1, "{\"profile\":\"lab\",\"description\":\"Hall 1\",\"cpuLines\":[\"tank=192.0.2.9\"]}"))
                .get("job");
        Map<String, Object> asks = null;
        for (int i = 0; i < 500 && (asks == null || asks.get("asking") == null); i++) {
            asks = object(((List<?>) JsonReader.readObject(send(page("/api/jobs")).body()).get("jobs")).getLast());
            Thread.sleep(5);
        }
        assertThat(String.valueOf(asks.get("question"))).contains("files", "Change the site profile lab?", "Hall 1", "tank=192.0.2.9", "lab.json");
        assertThat(info("description")).isNull();
        assertThat(post("/api/answer", "{\"job\":\"" + id + "\",\"question\":\"" + asks.get("asking") + "\",\"yes\":true}").statusCode())
                .isEqualTo(200);
        assertThat(ended(id)).containsEntry("code", 0L);
        // The open site has the new settings, under a new number.
        assertThat(info("description")).isEqualTo("Hall 1");
        assertThat(info("epoch")).isEqualTo(2L);
        assertThat(post("/api/jobs", TASK.formatted("site-remove", 2, "{\"profile\":\"lab\"}")).body()).contains("is open");
    }

    @Test
    void theSettingsOfTheSessionAndTheMemoryAreChecked() throws Exception {
        ui("127.0.0.1");
        assertThat(info("chosen")).isEqualTo(true);
        assertThat(api("/api/session", "{\"timeout\":\"7s\",\"anomalyReports\":true}").toString()).contains("7s", "session");
        assertThat(ended(api("/api/jobs", TASK.formatted("info", 1, "{\"cpu\":\"127.0.0.1\",\"port\":" + cpu.port() + "}")).get("job"))
                .get("command")).asString().contains("--timeout=7s", "--anomaly-reports");
        assertThat(post("/api/session", "{\"timeout\":\"1h\"}").statusCode()).isEqualTo(400);
        assertThat(post("/api/memory", "{\"theme\":\"dark\",\"device\":{\"host\":\"192.0.2.1\"}}").statusCode()).isEqualTo(200);
        assertThat(post("/api/memory", "{\"password\":\"x\"}").statusCode()).isEqualTo(400);
        assertThat(post("/api/memory", "{}").statusCode()).isEqualTo(400);
        assertThat(info("memory").toString()).contains("dark", "192.0.2.1");
        assertThat(post("/api/memory", "{\"forget\":true}").statusCode()).isEqualTo(200);
        assertThat(info("memory").toString()).contains("dark").doesNotContain("192.0.2.1");
    }

    @Test
    void thePersonQuitsInThePage() throws Exception {
        cpu.profile("");
        ui("--site", "lab");
        assertThat(send(page("/api/quit").header("Origin", "http://example.com").header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("{}"))).statusCode()).isEqualTo(403);
        api("/api/jobs", TASK.formatted("watch", 1, "{\"cpu\":\"press\",\"addresses\":[\"counter\"],\"interval\":\"100ms\"}"));
        HttpResponse<String> asks = post("/api/quit", "{}");
        assertThat(asks.statusCode()).isEqualTo(409);
        assertThat(asks.body()).contains("tasks");
        assertThat(post("/api/quit", "{\"stop\":true}").statusCode()).isEqualTo(200);
        assertThat(server.join(java.time.Duration.ofSeconds(20))).isTrue();
        server = null;
    }

    @Test
    void theRunEndsWithoutAPageButNeverDuringATask() throws Exception {
        CompletableFuture<Void> end = new CompletableFuture<>();
        UiSession session = UiSession.plain("1", dir);
        try (UiServer s = UiServer.start(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0),
                (args, change, confirmer, stop, out, err) -> {
                    end.join();
                    return 0;
                }, session, java.time.Clock.systemUTC(), t -> { })) {
            URI url = s.url();
            base = "http://127.0.0.1:" + url.getPort();
            cookie = send(HttpRequest.newBuilder(url)).headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
            java.time.Duration idle = java.time.Duration.ofMillis(300);
            assertThat(s.await(java.time.Duration.ofMillis(100), java.util.Optional.of(idle))).isEmpty();
            api("/api/jobs", TASK.formatted("version", 1, "{}"));
            assertThat(s.await(java.time.Duration.ofMillis(900), java.util.Optional.of(idle))).isEmpty();
            end.complete(null);
            assertThat(s.await(java.time.Duration.ofSeconds(20), java.util.Optional.of(idle)).orElseThrow()).contains("--idle");
        }
    }

    @Test
    void theAddressOfThePageIsOneOfThisComputer() {
        for (String listen : List.of("0.0.0.0:80", "192.0.2.1:80", "example.com:80", "127.0.0.1", "127.0.0.1:99999", "[::]:80")) {
            assertThat(cpu.run("ui", "--listen", listen).code()).as(listen).isEqualTo(2);
        }
        assertThat(cpu.run("ui", "--listen", "127.0.0.1:0", "--port", "80").err()).contains("not both");
        assertThat(cpu.run("ui", "--idle", "10s").err()).contains("1m or more");
        assertThat(cpu.run("ui", "--listen", "localhost:0", "--duration", "50ms", "--idle", "1m").out()).startsWith("http://127.0.0.1:");
    }

    @Test
    void theFilesOfATaskComeAsOneArchive() throws Exception {
        cpu.profile("");
        ui("--site", "lab");
        Map<String, Object> survey = job("survey", "{\"snapshots\":true}");
        assertThat((List<?>) survey.get("files")).isNotEmpty();
        HttpResponse<byte[]> zip = http.send(page("/api/jobs/" + survey.get("job") + "/archive").build(), BodyHandlers.ofByteArray());
        assertThat(zip.headers().firstValue("Content-Disposition").orElseThrow()).contains("attachment", "files.zip");
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip.body()))) {
            assertThat(in.getNextEntry().getName()).doesNotContain("/", "\\").endsWith(".json");
            assertThat(in.readAllBytes()).isNotEmpty();
        }
        assertThat(send(page("/api/jobs/" + "0".repeat(32) + "/archive")).statusCode()).isEqualTo(404);
    }
}
