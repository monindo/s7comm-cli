package com.monindo.protocol.s7comm.cli;

import java.io.InputStream;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Where a run writes, asks and finds its settings.
 *
 * @param data     takes text for the standard output, and sends it at once
 * @param note     takes one line for the standard error
 * @param terminal whether a person reads the output
 * @param confirm  asks a yes or no question
 * @param in       gives the standard input
 * @param env      the environment variables
 * @param via      who runs the command
 * @param lock     why every change is refused, or empty
 * @param session  the random identifier of the run in the audit trail
 * @param stop     asks this run alone to stop, or empty when only the end of the process does
 * @param browser  opens the page of a directory in the browser of the person, and tells whether it started
 */
public record Console(Consumer<String> data, Consumer<String> note, boolean terminal, Confirmer confirm,
        Supplier<InputStream> in, Map<String, String> env, Via via, Optional<String> lock, String session, Optional<StopSignal> stop,
        Predicate<Path> browser) {

    /** Who runs a command. */
    public enum Via {
        /** A person or a script, on the command line. */
        CLI,
        /** An AI agent, through {@code s7 mcp}. It writes only what the site profile lists. */
        MCP,
        /** A person, in the page of {@code s7 ui}. */
        UI;

        /** The word in the audit trail. */
        public String word() {
            return switch (this) {
                case CLI -> "cli";
                case MCP -> "mcp";
                case UI -> "ui";
            };
        }
    }

    /** Copies the environment. */
    public Console {
        env = Map.copyOf(env);
    }

    /** The console of a run on the command line. It opens no browser: see {@link #withBrowser}. */
    public static Console of(PrintWriter out, PrintWriter err, boolean terminal, Confirmer confirm,
            Supplier<InputStream> in, Map<String, String> env) {
        return new Console(text -> {
            out.print(text);
            out.flush();
        }, err::println, terminal, confirm, in, env, Via.CLI, Optional.empty(), newSession(), Optional.empty(), p -> false);
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private static String newSession() {
        return HexFormat.of().toHexDigits(RANDOM.nextInt());
    }

    /** The console of one command that a server of this command runs: it has its own output, and its own session. */
    public Console child(PrintWriter out, PrintWriter err, Confirmer answer, Via who, Optional<String> refusal) {
        Console c = of(out, err, false, answer, InputStream::nullInputStream, env);
        return new Console(c.data(), c.note(), false, answer, c.in(), env, who, lock.or(() -> refusal), c.session(), Optional.empty(),
                c.browser());
    }

    /** The same console, for a run that this signal stops. */
    public Console stoppedBy(StopSignal signal) {
        return new Console(data, note, terminal, confirm, in, env, via, lock, session, Optional.of(signal), browser);
    }

    /** The same console, for a run that can open a browser. */
    public Console withBrowser(Predicate<Path> opener) {
        return new Console(data, note, terminal, confirm, in, env, via, lock, session, stop, opener);
    }

    /** The same console with one more environment variable, or without it when the value is {@code null}. */
    public Console with(String name, String value) {
        Map<String, String> m = new HashMap<>(env);
        if (value == null) {
            m.remove(name);
        } else {
            m.put(name, value);
        }
        return new Console(data, note, terminal, confirm, in, m, via, lock, session, stop, browser);
    }

    /** An environment variable; a blank one is as good as none. */
    public Optional<String> env(String name) {
        return Optional.ofNullable(env.get(name)).filter(v -> !v.isBlank());
    }
}
