package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** What {@code undo} makes of a session of several writes. */
@Timeout(60)
class UndoTest extends ProbeFixture {

    private int s7(String... args) {
        out = new StringWriter();
        PrintWriter o = new PrintWriter(out, true);
        return Main.run(Console.of(o, o, false, q -> Optional.empty(), InputStream::nullInputStream, env), o, o, args);
    }

    private static String step(String name, String address, String value, boolean restore) {
        return "{\"name\":\"" + name + "\",\"cpu\":\"127.0.0.1\",\"write\":\"" + address + "\",\"value\":" + value + ",\"restore\":"
                + restore + "}";
    }

    private int checkout(int port, String... steps) throws Exception {
        Path plan = Files.writeString(Files.createTempFile(dirs, "plan", ".json"), "{\"schema\":\"s7comm-checkout/1\",\"title\":"
                + "\"t\",\"steps\":[" + String.join(",", steps) + "]}");
        return s7("checkout", plan.toString(), "--port", Integer.toString(port), "--yes");
    }

    private long word() {
        return memory.get("DB1.DBW0:INT").asLong();
    }

    /** The program of the CPU limits the value of the plan. */
    private int limited() throws Exception {
        return classic(b -> b.callbackExecutor(Runnable::run).onWrite(e -> {
            if (word() > 9 && word() < 20) {
                memory.set("DB1.DBW0:INT", S7Value.int16(9));
            }
        }));
    }

    @Test
    void aLimitedValueThatIsBackStays() throws Exception {
        assertThat(checkout(limited(), step("a", "DB1.DBW0:INT", "10", true))).as(out.toString()).isZero();
        assertThat(word()).isEqualTo(7);
        assertThat(s7("undo", "--yes")).isZero();
        assertThat(out.toString()).contains("left no value changed");
        assertThat(word()).isEqualTo(7);
    }

    @Test
    void theFirstValueGoesBackAfterALimitedOne() throws Exception {
        checkout(limited(), step("a", "DB1.DBW0:INT", "10", false), step("b", "DB1.DBW0:INT", "20", false));
        assertThat(s7("undo", "--yes")).as(out.toString()).isZero();
        assertThat(word()).isEqualTo(7);
    }

    @Test
    void theFirstValueGoesBackAfterWritesThatShareOctets() throws Exception {
        checkout(classic(b -> b), step("a", "DB1.DBW0:INT", "8", false), step("b", "DB1.DBB1", "20", false),
                step("c", "DB1.DBW0:INT", "30", false));
        s7("undo", "--yes");
        assertThat(word()).as(out.toString()).isEqualTo(7);
    }

    /** A confirmed write leaves the whole value: any other one belongs to somebody else. */
    @Test
    void aValueOfSomebodyElseStays() throws Exception {
        int port = classic(b -> b);
        checkout(port, step("a", "DB1.DBX10.0:BOOL[8]", Collections.nCopies(8, true).toString(), false));
        memory.set("DB1.DBB10", S7Value.of(S7Type.BYTE, 5L));
        assertThat(s7("undo", "--yes")).as(out.toString()).isEqualTo(ExitCode.REFUSED.code());
        assertThat(memory.get("DB1.DBB10").asLong()).isEqualTo(5);
        checkout(port, step("a", "DB1.DBW12:INT[2]", "[5,6]", false));
        memory.set("DB1.DBW12:INT", S7Value.int16(0));
        assertThat(s7("undo", "--yes")).as(out.toString()).isEqualTo(ExitCode.REFUSED.code());
    }

    /** The client refuses the text before it sends it. */
    @Test
    void aTextThatDoesNotFitIsAWrongUse() throws Exception {
        int port = plus(b -> b);
        assertThat(s7("plus", "write", "127.0.0.1", "--port", Integer.toString(port), "--certificate", plus.certificateSha256(),
                "Tank.name", "muchtoolongtext", "--yes")).isEqualTo(ExitCode.USAGE.code());
        assertThat(out.toString()).contains("the text has 15 characters").doesNotContain("Exception");
        assertThat(Files.readString(audit())).contains("failed: the text has").doesNotContain("unknown");
    }

    private Path audit() {
        return dirs.resolve("state").resolve("audit.jsonl");
    }

    /** Many sessions that left nothing, in a file of the largest size. */
    @Test
    @Timeout(20)
    void aFullTrailIsReadOnce() throws Exception {
        int port = classic(b -> b);
        checkout(port, step("a", "DB1.DBW0:INT", "10", true));
        String session = Files.readString(audit());
        String id = session.replaceAll("(?s).*?\"session\":\"([^\"]+)\".*", "$1");
        StringBuilder all = new StringBuilder();
        for (int i = 0; all.length() < 9_500_000; i++) {
            all.append(session.replace("\"session\":\"" + id + "\"", "\"session\":\"" + i + "\""));
        }
        Files.writeString(audit(), all);
        assertThat(s7("undo", "--yes")).isZero();
        assertThat(out.toString()).contains("left no value changed");
    }

    /** The lines of S7comm are lost: a line over S7comm-plus alone does not tell how to write the address. */
    @Test
    void anAddressNeedsAConnectionOfS7comm() throws Exception {
        checkout(classic(b -> b), step("a", "DB1.DBW0:INT", "10", false));
        Files.writeString(audit(), Files.readString(audit()).replaceAll("\"tsaps\":\"[^\"]*\"",
                "\"protocol\":\"s7comm-plus\",\"security\":\"tls\",\"certificateSha256\":\"" + "0".repeat(64) + "\""));
        assertThat(s7("undo", "--yes")).as(out.toString()).isEqualTo(ExitCode.USAGE.code());
        assertThat(out.toString()).contains("no connection of S7comm");
    }
}
