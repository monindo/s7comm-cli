package com.monindo.protocol.s7comm.cli;

import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.S7Memory;
import com.monindo.protocol.s7comm.server.S7Server;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A server on the loopback interface, and runs of the command whose directories are in a temporary one. */
public final class TestCpu implements AutoCloseable {

    /** What a run gave. */
    public record Run(int code, String out, String err) {
    }

    /** The memory of the server. */
    public final S7Memory memory = S7Memory.builder().dataBlock(1, 256).dataBlock(2, 64).area(S7Area.MARKERS, 16)
            .timers(4).build();
    /** The environment of the runs. */
    public final Map<String, String> env = new HashMap<>();
    private final Path dir;
    private final S7Server server;

    public TestCpu(Path dir) throws IOException {
        this.dir = dir;
        env.putAll(env(dir));
        memory.set("DB1.DBW0:INT", S7Value.int16(7));
        memory.set("DB1.DBD4:REAL", S7Value.real(0.1f));
        server = S7Server.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).memory(memory)
                .policy(AccessPolicy.builder().allowDataBlock(1).build()).build();
        server.start();
    }

    /** The environment that keeps a run out of the directories of the user. */
    public static Map<String, String> env(Path dir) {
        return Map.of("S7_CONFIG_DIR", dir.resolve("config").toString(), "S7_STATE_DIR", dir.resolve("state").toString());
    }

    public int port() {
        return server.address().getPort();
    }

    /** The counter of the tests, 7 at the start. */
    public long counter() {
        return memory.get("DB1.DBW0:INT").asLong();
    }

    public Path audit() {
        return dir.resolve("state").resolve("audit.jsonl");
    }

    /** Writes the site profile {@code lab}. Its CPU {@code press} is the server; the text goes after the CPUs. */
    public void profile(String more) throws IOException {
        Path sites = Files.createDirectories(dir.resolve("config").resolve("sites"));
        Files.writeString(sites.resolve("lab.json"), """
                {"schema": "s7comm-site/1",
                 "cpus": {"press": {"host": "127.0.0.1", "port": %d, "slot": 2, "type": "op", "timeout": "2s",
                   "addresses": {"counter": "DB1.DBW0:INT", "speed": "DB1.DBD4:REAL"}}}%s}
                """.formatted(port(), more));
    }

    /**
     * Writes the site profile {@code lab} with a CPU that S7comm-plus reaches, {@code tank}. The profile names {@code level}
     * and {@code count} in it, and an agent may write the count.
     */
    public void plusProfile(int port, String certificate) throws IOException {
        Path sites = Files.createDirectories(dir.resolve("config").resolve("sites"));
        Files.writeString(sites.resolve("lab.json"), """
                {"schema": "s7comm-site/1",
                 "cpus": {"tank": {"host": "127.0.0.1", "port": %d, "certificate": "%s", "weakestSecurity": "tls",
                   "variables": {"level": "Tank.level", "count": "Tank.count"}}, "old": {"host": "127.0.0.1"}},
                 "mcp": {"writableVariables": ["tank count"]}}
                """.formatted(port, certificate));
    }

    /** The console of a run. */
    public Console console(PrintWriter out, PrintWriter err, InputStream in) {
        return Console.of(out, err, false, q -> Optional.empty(), () -> in, env);
    }

    /** A run on a terminal, where a person gives the same answer to each question. */
    public Run onTerminal(boolean answer, String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(err, true);
        int code = Main.run(Console.of(o, e, true, q -> {
            e.println(q);
            return Optional.of(answer);
        }, InputStream::nullInputStream, env), o, e, args);
        return new Run(code, out.toString(), err.toString());
    }

    public Run run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(err, true);
        int code = Main.run(console(o, e, InputStream.nullInputStream()), o, e, args);
        return new Run(code, out.toString(), err.toString());
    }

    /** A command with the address and the port of the server after its name. */
    public Run cpu(String command, String... more) {
        List<String> args = new java.util.ArrayList<>(List.of(command, "127.0.0.1", "--port", Integer.toString(port())));
        args.addAll(Arrays.asList(more));
        return run(args.toArray(String[]::new));
    }

    @Override
    public void close() {
        server.close();
    }
}
