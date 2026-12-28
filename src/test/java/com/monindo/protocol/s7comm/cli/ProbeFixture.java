package com.monindo.protocol.s7comm.cli;

import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.S7Memory;
import com.monindo.protocol.s7comm.server.S7Server;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

/** Servers on the loopback interface, runs of {@code probe} and {@code probe-write}, and their report. */
abstract class ProbeFixture {

    @TempDir
    Path dirs;
    final Map<String, String> env = new HashMap<>();
    final S7Memory memory = S7Memory.builder().dataBlock(1, 1200).area(S7Area.MARKERS, 16).area(S7Area.INPUTS, 4)
            .area(S7Area.OUTPUTS, 4).build();
    final SymbolMemory symbols = SymbolMemory.builder().dataBlock(1, "Tank", b -> b.variable("level", S7Type.REAL)
            .variable("count", S7Type.INT).text("name", S7Type.STRING, 8).array("counts", S7Type.INT, 1, 3)).build();
    /** The writes that a server took. */
    final AtomicInteger writes = new AtomicInteger();
    S7Server classic;
    S7PlusServer plus;
    Path report;
    String timeout = "2s";
    boolean terminal;
    Optional<Boolean> answer = Optional.empty();
    Consumer<String> asked = q -> {
    };
    StringWriter out;
    StringWriter err;

    @BeforeEach
    void prepare() {
        env.putAll(TestCpu.env(dirs));
        report = dirs.resolve("report.json");
        memory.set("DB1.DBW0:INT", S7Value.int16(7));
        memory.set("DB1.DBD4:REAL", S7Value.real(0.5f));
        memory.set("DB1.DBB8", S7Value.of(S7Type.BYTE, 0xA5L));
        symbols.set("Tank.count", S7Value.int16(3));
    }

    @AfterEach
    void stop() {
        if (classic != null) {
            classic.close();
        }
        if (plus != null) {
            plus.close();
        }
    }

    static InetSocketAddress any() {
        return new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
    }

    int classic(java.util.function.UnaryOperator<S7Server.Builder> more) throws IOException {
        classic = more.apply(S7Server.builder(any()).memory(memory).onWrite(e -> writes.incrementAndGet()).policy(
                AccessPolicy.builder().allowDataBlock(1).allowClock().allowControl().build())).build();
        classic.start();
        return classic.address().getPort();
    }

    int plus(java.util.function.UnaryOperator<S7PlusServer.Builder> more) throws IOException {
        plus = more.apply(S7PlusServer.builder(any()).memory(symbols).onWrite(e -> writes.incrementAndGet()).policy(
                AccessPolicy.builder().allowDataBlock(1).allowClock().allowControl().build())).build();
        plus.start();
        return plus.address().getPort();
    }

    int run(String command, int port, String... more) {
        out = new StringWriter();
        err = new StringWriter();
        PrintWriter o = new PrintWriter(out, true);
        PrintWriter e = new PrintWriter(err, true);
        List<String> args = new ArrayList<>(List.of(command, "127.0.0.1", "--port", Integer.toString(port), "--file",
                report.toString(), "--timeout", timeout));
        args.addAll(List.of(more));
        return Main.run(Console.of(o, e, terminal, q -> {
            e.println(q);
            asked.accept(q);
            return answer;
        }, java.io.InputStream::nullInputStream, env), o, e, args.toArray(String[]::new));
    }

    Map<String, Object> json() throws Exception {
        return JsonReader.readObject(Files.readString(report));
    }

    Map<?, ?> check(String protocol, String name) throws Exception {
        for (Object c : (List<?>) json().get("checks")) {
            Map<?, ?> m = (Map<?, ?>) c;
            if (protocol.equals(m.get("protocol")) && name.equals(m.get("name"))) {
                return m;
            }
        }
        throw new AssertionError("no check " + name + " in " + Files.readString(report));
    }

    Object outcome(String protocol, String name) throws Exception {
        return check(protocol, name).get("outcome");
    }
}
