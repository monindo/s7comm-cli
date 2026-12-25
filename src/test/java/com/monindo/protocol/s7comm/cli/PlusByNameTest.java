package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.mcp.McpTestClient;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The site profile, the agent and the way back of a write, with variables by name. */
@Timeout(90)
class PlusByNameTest {

    @TempDir
    private Path dir;
    private TestCpu cpu;
    private S7PlusServer server;
    private final SymbolMemory memory = SymbolMemory.builder().dataBlock(1, "Tank", b -> b.variable("level", S7Type.REAL)
            .variable("count", S7Type.INT)).build();

    @BeforeEach
    void start() throws Exception {
        cpu = new TestCpu(dir);
        memory.set("Tank.level", S7Value.real(12.5f));
        server = S7PlusServer.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).memory(memory)
                .policy(AccessPolicy.builder().allowDataBlock(1).build()).build();
        server.start();
        cpu.plusProfile(server.address().getPort(), server.certificateSha256());
    }

    @AfterEach
    void stop() {
        server.close();
        cpu.close();
    }

    private long count() {
        return memory.get("Tank.count").asLong();
    }

    @Test
    void theProfileNamesVariables() {
        assertThat(cpu.run("site", "lab").out()).contains("\"byName\": true", "\"byName\": false", "Tank.level",
                "\"tank count\"");
        assertThat(cpu.run("plus", "read", "--site", "lab", "tank", "level", "Tank.count").out()).contains(
                "\"name\": \"level\"", "\"variable\": \"Tank.level\"", "\"value\": 12.5");
        assertThat(cpu.run("plus", "watch", "--site", "lab", "tank", "level", "--count", "1").out()).contains(
                "\"name\":\"level\"");
        assertThat(cpu.run("plus", "snapshot", "--site", "lab", "tank").out()).contains("\"name\": \"count\"");
        assertThat(cpu.run("plus", "write", "--site", "lab", "tank", "count", "5", "--yes").code()).isZero();
        assertThat(count()).isEqualTo(5);
        assertThat(cpu.run("undo", "--yes").err()).contains("give the same --site");
        assertThat(cpu.run("undo", "--yes", "--site", "lab").code()).isZero();
        assertThat(count()).isZero();
    }

    @Test
    void anAgentWritesOnlyTheListedVariables() throws Exception {
        try (McpTestClient c = McpTestClient.cli(cpu, "mcp", "--site", "lab", "--allow-write")) {
            c.initialize();
            assertThat(c.result("tools/list", Map.of()).toString()).contains("Allowed: tank count.");
            Map<String, Object> at = Map.of("cpu", "tank");
            assertThat(c.call("session_info", at).toString()).contains("isError=false", "security=tls");
            assertThat(c.call("list_variables", at).toString()).contains("Tank.level");
            assertThat(c.call("read_variables", Map.of("cpu", "tank", "names", List.of("level"))).toString())
                    .contains("value=12.5");
            assertThat(c.call("watch_variables", Map.of("cpu", "tank", "names", List.of("level"), "duration", "5s", "count",
                    1L)).toString()).contains("isError=false", "12.5");
            assertThat(c.call("snapshot_variables", at).toString()).contains("s7comm-cli/snapshot/1");
            // The name of the profile, the name in the CPU, and another way to write it are one variable.
            int value = 7;
            for (String name : List.of("count", "Tank.count", "\"Tank\".\"count\"")) {
                assertThat(c.call("write_variable", Map.of("cpu", "tank", "name", name, "values",
                        List.of(Integer.toString(++value))))).as(name).containsEntry("isError", false);
                assertThat(count()).isEqualTo(value);
            }
            assertThat(c.call("write_variable", Map.of("cpu", "tank", "name", "level", "values", List.of("1"))).toString())
                    .contains("isError=true", "mcp.writableVariables");
            for (String other : List.of("old", "127.0.0.1")) {
                assertThat(c.call("session_info", Map.of("cpu", other)).toString()).as(other).contains("isError=true");
            }
        }
        assertThat(memory.get("Tank.level").asDouble()).isEqualTo(12.5);
        assertThat(cpu.audit()).content().contains("\"via\":\"mcp\"", "\"variable\":\"Tank.count\"");
    }
}
