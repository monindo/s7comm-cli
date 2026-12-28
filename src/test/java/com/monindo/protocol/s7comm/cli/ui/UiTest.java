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
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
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
        PipedWriter out = new PipedWriter();
        BufferedReader from = new BufferedReader(new PipedReader(out, 1 << 16));
        CompletableFuture<Integer> code = new CompletableFuture<>();
        String[] args = java.util.stream.Stream.concat(java.util.stream.Stream.of("ui", "--for", "60s"),
                java.util.Arrays.stream(globals)).toArray(String[]::new);
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(new StringWriter(), true);
        server = Thread.ofPlatform().start(() -> code.complete(Main.run(cpu.console(o, e,
                InputStream.nullInputStream()), o, e, args)));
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
        return ended(api("/api/jobs", "{\"operation\":\"" + operation + "\",\"arguments\":" + arguments + "}").get("job"));
    }

    private String result(String operation, String arguments) throws Exception {
        return send(page("/api/jobs/" + job(operation, arguments).get("job") + "/result")).body();
    }

    private static String plan(Map<String, Object> job) {
        return "{\"plan\":\"" + job.get("plan") + "\"}";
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
        Object live = api("/api/jobs", "{\"operation\":\"watch\",\"arguments\":{\"cpu\":\"press\",\"addresses\":[\"counter\"],"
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
}
