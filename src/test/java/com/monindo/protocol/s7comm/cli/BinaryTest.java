package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** The packaged CLI as a process. It runs when {@code -Ds7comm.cli.command} gives the command that starts it. */
class BinaryTest {

    private record Run(int code, String out) {
    }

    private static Run run(String... args) throws IOException, InterruptedException {
        String command = System.getProperty("s7comm.cli.command", "").strip();
        assumeTrue(!command.isEmpty(), "set -Ds7comm.cli.command to test the packaged CLI");
        List<String> line = new ArrayList<>(Arrays.asList(command.split(" ")));
        line.addAll(Arrays.asList(args));
        Process p = new ProcessBuilder(line).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor(30, TimeUnit.SECONDS)).isTrue();
        return new Run(p.exitValue(), out);
    }

    @Test
    void theCommandRuns() throws Exception {
        assertThat(run("--version").out()).startsWith("s7 ");
        assertThat(run("--help").code()).isZero();
        assertThat(run("--no-such-option").code()).isEqualTo(2);
    }
}
