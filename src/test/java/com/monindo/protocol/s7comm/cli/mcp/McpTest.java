package com.monindo.protocol.s7comm.cli.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.TestCpu;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** {@code s7 mcp} against a real server: what an agent can do, and what it cannot. */
@Timeout(90)
class McpTest {

    private static final String WRITABLE = ", \"mcp\": {\"writable\": [\"press counter\"]}";
    private static final Map<String, Object> MODERN_META = Map.of("io.modelcontextprotocol/protocolVersion",
            "2026-07-28", "io.modelcontextprotocol/clientCapabilities", Map.of("elicitation",
                    Map.of("form", Map.of())));
    private static final Map<String, Object> YES = Map.of("confirm", Map.of("action", "accept", "content",
            Map.of("confirm", true)));

    @TempDir
    private Path dir;
    private TestCpu cpu;

    @BeforeEach
    void start() throws IOException {
        cpu = new TestCpu(dir);
    }

    @AfterEach
    void stop() {
        cpu.close();
    }

    @Test
    void theReadToolsReadAndThereIsNoWrite() throws Exception {
        Map<String, Object> at = Map.of("cpu", "127.0.0.1", "port", (long) cpu.port());
        try (McpTestClient c = McpTestClient.cli(cpu, "mcp")) {
            assertThat(c.initialize().toString()).contains("Read-only");
            assertThat(c.result("tools/list", Map.of()).toString()).contains("name=read").doesNotContain("name=write");
            for (String tool : List.of("probe", "info", "blocks", "clock")) {
                assertThat(c.call(tool, at)).as(tool).containsEntry("isError", false);
            }
            Map<String, Object> read = new LinkedHashMap<>(at);
            read.put("addresses", List.of("DB1.DBW0:INT", "DB1.DBD4:REAL"));
            assertThat(c.call("read", read).toString()).contains("value=7", "value=0.1");
            assertThat(c.call("snapshot", read).toString()).contains("s7comm-cli/snapshot/1");
            Map<String, Object> watch = new LinkedHashMap<>(read);
            watch.putAll(Map.of("duration", "5s", "count", 2L, "interval", "100ms"));
            assertThat(c.call("watch", watch).toString()).contains(McpServer.WATCH_SCHEMA, "count=2");
            assertThat(c.call("list_cpus", Map.of()).toString()).contains("s7comm-cli/sites/1");
            Map<String, Object> write = Map.of("name", "write", "arguments", Map.of("cpu", "127.0.0.1"));
            assertThat(c.error("tools/call", write)).containsEntry("message", "unknown tool: write");
        }
    }

    @Test
    void withAProfileAnAgentReachesOnlyItsCpus() throws Exception {
        cpu.profile("");
        try (McpTestClient c = McpTestClient.cli(cpu, "mcp", "--site", "lab")) {
            c.initialize();
            assertThat(c.call("list_cpus", Map.of()).toString()).contains("press", "speed", "DB1.DBD4:REAL");
            assertThat(c.call("read", Map.of("cpu", "press", "addresses", List.of("speed"))).toString())
                    .contains("value=0.1");
            assertThat(c.call("info", Map.of("cpu", "127.0.0.1", "port", (long) cpu.port())).toString())
                    .contains("isError=true", "only the CPUs of the profile");
            assertThat(c.call("info", Map.of("cpu", "press", "slot", 3L)).toString())
                    .contains("isError=true", "cannot replace");
        }
    }

    @Test
    void theWriteToolChangesOnlyWhatTheProfileLists() throws Exception {
        cpu.profile(WRITABLE);
        try (McpTestClient c = McpTestClient.cli(cpu, "mcp", "--site", "lab", "--allow-write")) {
            c.initialize();
            assertThat(c.result("tools/list", Map.of()).toString()).contains("Allowed: press counter.");
            assertThat(c.call("write", write("11"))).containsEntry("isError", false);
            assertThat(cpu.counter()).isEqualTo(11);
            // The address of a listed name is the same address. The same octets with another type are not.
            assertThat(c.call("write", Map.of("cpu", "press", "address", "DB1.DBW0:INT", "values", List.of("12"))))
                    .containsEntry("isError", false);
            for (String other : List.of("speed", "DB1.DBW0:WORD", "DB1.DBW0:INT[2]")) {
                List<String> values = other.endsWith("]") ? List.of("1", "2") : List.of("1");
                assertThat(c.call("write", Map.of("cpu", "press", "address", other, "values", values)).toString())
                        .as(other).contains("isError=true", "mcp.writable");
            }
            assertThat(c.call("write", Map.of("cpu", "press", "slot", 3L, "address", "counter", "values",
                    List.of("1"))).toString()).contains("isError=true");
        }
        assertThat(cpu.counter()).isEqualTo(12);
        assertThat(cpu.audit()).content().contains("\"via\":\"mcp\"");
        // A person undoes the write of an agent only by its session.
        assertThat(cpu.run("undo", "--site", "lab", "--yes").code()).isEqualTo(2);
    }

    @Test
    void theOptionsThatCannotBeHonouredAreRefused() throws Exception {
        cpu.profile("");
        assertThat(cpu.run("mcp", "--validate-each-write").code()).isEqualTo(2);
        assertThat(cpu.run("mcp", "--allow-write").code()).isEqualTo(2);
        assertThat(cpu.run("mcp", "--allow-write", "--site", "lab").err()).contains("mcp.writable");
        cpu.profile(WRITABLE + ", \"readOnly\": true");
        assertThat(cpu.run("mcp", "--allow-write", "--site", "lab").err()).contains("read-only");
        cpu.profile(WRITABLE);
        try (McpTestClient c = asking()) {
            c.initialize();
            // This client cannot ask the person, so nothing is written.
            assertThat(c.call("write", write("12")).toString()).contains("isError=true", "elicitation");
        }
        assertThat(cpu.counter()).isEqualTo(7);
    }

    private McpTestClient asking() throws IOException {
        cpu.profile(WRITABLE);
        return McpTestClient.cli(cpu, "mcp", "--site", "lab", "--allow-write", "--validate-each-write");
    }

    private static Map<String, Object> write(String value) {
        return Map.of("cpu", "press", "address", "counter", "values", List.of(value));
    }

    private static Map<String, Object> modern(String value, Object state, Object responses) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("_meta", MODERN_META);
        p.put("name", "write");
        p.put("arguments", write(value));
        if (state != null) {
            p.put("requestState", state);
        }
        if (responses != null) {
            p.put("inputResponses", responses);
        }
        return p;
    }

    @Test
    @SuppressWarnings("unchecked")
    void aLegacyClientAsksThePersonBeforeAWrite() throws Exception {
        try (McpTestClient c = asking()) {
            c.initialize(Map.of("elicitation", Map.of()));
            for (boolean accept : new boolean[] {true, false}) {
                c.send(Map.of("jsonrpc", "2.0", "id", 50, "method", "tools/call", "params",
                        Map.of("name", "write", "arguments", write(accept ? "42" : "43"))));
                Map<String, Object> ask = c.next();
                assertThat(ask).containsEntry("method", "elicitation/create");
                assertThat(ask.toString()).contains("DB1.DBW0:INT");
                c.send(Map.of("jsonrpc", "2.0", "id", ask.get("id"), "result", accept
                        ? Map.of("action", "accept", "content", Map.of("confirm", true))
                        : Map.of("action", "decline")));
                Map<String, Object> result = (Map<String, Object>) c.next().get("result");
                assertThat(result).containsEntry("isError", !accept);
                assertThat(cpu.counter()).isEqualTo(42);
            }
        }
    }

    @Test
    void aModernClientConfirmsWithARetryAndOnlyTheSamePlan() throws Exception {
        try (McpTestClient c = asking()) {
            Map<String, Object> first = c.result("tools/call", modern("42", null, null));
            assertThat(first).containsEntry("resultType", "input_required");
            Map<String, Object> done = c.result("tools/call", modern("42", first.get("requestState"), YES));
            assertThat(done).containsEntry("isError", false);
            assertThat(cpu.counter()).isEqualTo(42);
            assertThat(c.result("tools/call", modern("42", first.get("requestState"), YES)).toString())
                    .contains("unknown, used or expired");

            first = c.result("tools/call", modern("44", null, null));
            assertThat(c.result("tools/call", modern("45", first.get("requestState"), YES)).toString())
                    .contains("not those of the call");

            first = c.result("tools/call", modern("46", null, null));
            assertThat(cpu.cpu("write", "DB1.DBW0:INT", "17", "--yes").code()).isZero();
            assertThat(c.result("tools/call", modern("46", first.get("requestState"), YES)).toString())
                    .contains("not the one that the person confirmed");
            assertThat(cpu.counter()).isEqualTo(17);

            first = c.result("tools/call", modern("47", null, null));
            assertThat(c.result("tools/call", modern("47", first.get("requestState"),
                    Map.of("confirm", Map.of("action", "decline")))).toString()).contains("did not accept");
        }
    }
}
