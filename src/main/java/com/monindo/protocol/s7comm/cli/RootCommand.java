package com.monindo.protocol.s7comm.cli;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

/** The root command {@code s7}. */
@Command(name = "s7", mixinStandardHelpOptions = true, versionProvider = RootCommand.Versions.class,
        synopsisSubcommandLabel = "COMMAND",
        description = "Read and write SIMATIC S7 CPUs over the classic S7 protocol or S7comm-plus, and simulate a CPU.",
        footer = {"", "Exit codes: 0 success, 1 internal error, 2 usage, 3 no answer, 4 refused by the CPU, "
                + "5 refused by a safety rule, 6 partial result."})
public final class RootCommand implements Callable<Integer> {

    @Spec
    private CommandSpec spec;

    /** Without a command: the usage on standard error, and a usage error. */
    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.USAGE.code();
    }

    /** The text of {@code s7 --version}. */
    public static final class Versions implements IVersionProvider {

        @Override
        public String[] getVersion() {
            return new String[] {"s7 " + version()};
        }
    }

    /** The version of the command. */
    public static String version() {
        return version("version");
    }

    /** The version of a part: {@code version} for the command, or {@code common}, {@code client} or {@code server}. */
    public static String version(String part) {
        Properties p = new Properties();
        try (InputStream in = RootCommand.class.getResourceAsStream("build.properties")) {
            p.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return p.getProperty(part);
    }
}
