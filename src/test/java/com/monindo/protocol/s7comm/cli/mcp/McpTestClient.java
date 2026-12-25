package com.monindo.protocol.s7comm.cli.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.Main;
import com.monindo.protocol.s7comm.cli.TestCpu;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** A scripted MCP client: writes messages to the server, one a line, and reads its answers. */
public final class McpTestClient implements AutoCloseable {

    private final PipedOutputStream toServer = new PipedOutputStream();
    private final PipedInputStream input;
    private final LinkedBlockingQueue<String> lines = new LinkedBlockingQueue<>();
    private final StringWriter err = new StringWriter();
    private final AtomicInteger ids = new AtomicInteger();
    private final Thread thread;
    private volatile int code = -1;

    private McpTestClient(Consumer<McpTestClient> body) throws IOException {
        input = new PipedInputStream(toServer, 4 << 20);
        thread = new Thread(() -> body.accept(this), "mcp-test-server");
        thread.start();
    }

    /** A server with a scripted runner. */
    public static McpTestClient server(McpServer.Runner runner, Path files) throws IOException {
        return server(runner, files, Clock.systemUTC());
    }

    /** A server with a scripted runner and the given clock. */
    public static McpTestClient server(McpServer.Runner runner, Path files, Clock clock) throws IOException {
        return new McpTestClient(c -> {
            try {
                new McpServer(c.input, c.lines::add, runner, line -> { }, "9.9.9", files, clock).run();
                c.code = 0;
            } catch (IOException e) {
                c.code = 1;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** {@code s7 mcp}, as a program starts it. */
    public static McpTestClient cli(TestCpu cpu, String... args) throws IOException {
        return new McpTestClient(c -> {
            PrintWriter out = new PrintWriter(new Lines(c.lines), true);
            PrintWriter err = new PrintWriter(c.err, true);
            c.code = Main.run(cpu.console(out, err, c.input), out, err, args);
        });
    }

    /** Sends one message. */
    public void send(Object message) throws IOException {
        sendRaw((Json.write(message, false) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    /** Sends octets as they are. */
    public void sendRaw(byte[] octets) throws IOException {
        toServer.write(octets);
        toServer.flush();
    }

    /** The next message of the server, at most 30 s; it is ASCII. */
    public Map<String, Object> next() throws Exception {
        String line = lines.poll(30, TimeUnit.SECONDS);
        assertThat(line).as("an answer of the server; error output: " + err).isNotNull();
        assertThat(line.chars().allMatch(ch -> ch >= 0x20 && ch < 0x7f)).as(line).isTrue();
        return JsonReader.readObject(line);
    }

    /** Whether no message comes in the time. */
    public boolean quiet(long millis) throws InterruptedException {
        return lines.poll(millis, TimeUnit.MILLISECONDS) == null;
    }

    /** Sends a request and gives its answer. */
    public Map<String, Object> request(String method, Map<String, Object> params) throws Exception {
        int id = ids.incrementAndGet();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("method", method);
        if (params != null) {
            m.put("params", params);
        }
        send(m);
        Map<String, Object> answer = next();
        assertThat(answer.get("id")).isEqualTo((long) id);
        return answer;
    }

    /** Sends a notification. */
    public void notify(String method, Map<String, Object> params) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("method", method);
        if (params != null) {
            m.put("params", params);
        }
        send(m);
    }

    /** The result of a request: fails when the answer is an error. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> result(String method, Map<String, Object> params) throws Exception {
        Map<String, Object> a = request(method, params);
        assertThat(a).as(String.valueOf(a)).containsKey("result");
        return (Map<String, Object>) a.get("result");
    }

    /** The error of a request: fails when the answer is a result. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> error(String method, Map<String, Object> params) throws Exception {
        Map<String, Object> a = request(method, params);
        assertThat(a).as(String.valueOf(a)).containsKey("error");
        return (Map<String, Object>) a.get("error");
    }

    /** {@code initialize} as a client of 2025-11-25. */
    public Map<String, Object> initialize() throws Exception {
        return initialize(Map.of());
    }

    /** {@code initialize} as a client of 2025-11-25, with these capabilities. */
    public Map<String, Object> initialize(Map<String, Object> capabilities) throws Exception {
        Map<String, Object> r = result("initialize", Map.of("protocolVersion", "2025-11-25", "capabilities",
                capabilities, "clientInfo", Map.of("name", "test", "version", "1")));
        notify("notifications/initialized", null);
        return r;
    }

    /** A tool call; gives the result. */
    public Map<String, Object> call(String tool, Map<String, Object> arguments) throws Exception {
        return result("tools/call", Map.of("name", tool, "arguments", arguments));
    }

    /** The error output of the CLI. */
    public String err() {
        return err.toString();
    }

    /** The exit code of the run, or -1 while it runs. */
    public int code() {
        return code;
    }

    /** Closes standard input and waits at most 30 s for the server. */
    @Override
    public void close() throws Exception {
        toServer.close();
        thread.join(30_000);
        assertThat(thread.isAlive()).as("the server stops when standard input closes").isFalse();
    }

    /** Splits what the CLI writes in lines. */
    private static final class Lines extends Writer {
        private final LinkedBlockingQueue<String> lines;
        private final StringBuilder sb = new StringBuilder();

        Lines(LinkedBlockingQueue<String> lines) {
            this.lines = lines;
        }

        @Override
        public synchronized void write(char[] cbuf, int off, int len) {
            for (int i = off; i < off + len; i++) {
                if (cbuf[i] == '\n') {
                    lines.add(sb.toString());
                    sb.setLength(0);
                } else if (cbuf[i] != '\r') {
                    sb.append(cbuf[i]);
                }
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }
}
