package com.monindo.protocol.s7comm.cli.args;

import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The typed and bounded arguments of a command that another program asks for in JSON: an agent, or the page of {@code s7 ui}.
 * They become the arguments of a command line, never a command line of the other program.
 */
public final class Arguments {

    /** The most characters of a text argument. */
    public static final int MAX_TEXT = 1024;
    private static final Pattern DURATION = Pattern.compile("[0-9]{1,9}(ms|s|m|h)");

    private Arguments() {
    }

    /** The type of an argument. */
    public enum Kind {
        /** A text. */
        TEXT,
        /** A list of texts. */
        TEXTS,
        /** An integer. */
        INTEGER,
        /** A flag: {@code true} gives the option. */
        FLAG,
        /** A duration: a number and a unit, {@code ms}, {@code s}, {@code m} or {@code h}. */
        DURATION
    }

    /**
     * An argument of a tool.
     *
     * @param name the name in the JSON arguments
     * @param kind its type
     * @param required whether a call must give it
     * @param description the text for the agent
     * @param option the command-line option, such as {@code --wait}, or empty for a parameter in position
     * @param min the smallest number, or the fewest items of a list
     * @param max the largest number, or the most items of a list
     */
    public record Arg(String name, Kind kind, boolean required, String description, Optional<String> option, long min,
               long max) {
    }

    /**
     * The command-line arguments of one call.
     *
     * @param options the options, each as {@code --name=value} or {@code --flag}
     * @param positionals the parameters in position, given after {@code --}
     */
    public record Call(List<String> options, List<String> positionals) {

        /** Copies the lists. */
        public Call {
            options = List.copyOf(options);
            positionals = List.copyOf(positionals);
        }
    }

    /** A text in position, 1 to {@value #MAX_TEXT} characters. */
    public static Arg text(String name, boolean required, String description) {
        return new Arg(name, Kind.TEXT, required, description, Optional.empty(), 1, MAX_TEXT);
    }

    /** A list of texts in position. */
    public static Arg texts(String name, boolean required, String description, int most) {
        return new Arg(name, Kind.TEXTS, required, description, Optional.empty(), 1, most);
    }

    /** An option with a range. */
    public static Arg option(String name, Kind kind, String option, String description, long min, long max) {
        return new Arg(name, kind, false, description, Optional.of(option), min, max);
    }

    /** An option that is a duration. */
    public static Arg duration(String name, String option, String description) {
        return new Arg(name, Kind.DURATION, false, description, Optional.of(option), 0, 0);
    }

    /**
     * Makes the command-line arguments of a call.
     *
     * @param name the name of the call, for the messages
     * @param args the arguments that it knows
     * @param given the arguments that it got, or {@code null} for none
     * @return the arguments
     * @throws IllegalArgumentException when an argument is unknown, missing or not valid; the message names it
     */
    public static Call call(String name, List<Arg> args, Object given) {
        if (given != null && !(given instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("the arguments must be an object");
        }
        Map<?, ?> values = given == null ? Map.of() : (Map<?, ?>) given;
        for (Object k : values.keySet()) {
            if (args.stream().noneMatch(a -> a.name().equals(k))) {
                throw new IllegalArgumentException("unknown argument '" + Text.oneLine(cut(String.valueOf(k)))
                        + "'; the arguments of " + name + " are: " + String.join(", ",
                        args.stream().map(Arg::name).toList()));
            }
        }
        List<String> options = new ArrayList<>();
        List<String> positionals = new ArrayList<>();
        for (Arg a : args) {
            Object v = values.get(a.name());
            if (v == null) {
                if (a.required()) {
                    throw new IllegalArgumentException("the argument '" + a.name() + "' is required");
                }
                continue;
            }
            switch (a.kind()) {
                case TEXT -> add(a, text(a, v), options, positionals);
                case DURATION -> add(a, duration(a, v), options, positionals);
                case FLAG -> {
                    if (!(v instanceof Boolean flag)) {
                        throw new IllegalArgumentException("'" + a.name() + "': give true or false");
                    }
                    if (flag) {
                        options.add(a.option().orElseThrow());
                    }
                }
                case INTEGER -> add(a, Long.toString(integer(a, v)), options, positionals);
                case TEXTS -> {
                    List<?> list = list(a, v);
                    for (Object o : list) {
                        add(a, text(a, o), options, positionals);
                    }
                }
            }
        }
        return new Call(options, positionals);
    }

    /**
     * The arguments of the command that runs a call.
     *
     * @param command the words of the command
     * @param call    its checked arguments
     * @param format  the output format
     * @return the arguments, with the positionals after {@code --} so that none is read as an option
     */
    public static List<String> commandLine(List<String> command, Call call, String format) {
        List<String> args = new ArrayList<>(command);
        args.add("--output=" + format);
        args.addAll(call.options());
        if (!call.positionals().isEmpty()) {
            args.add("--");
            args.addAll(call.positionals());
        }
        return args;
    }

    private static void add(Arg a, String value, List<String> options, List<String> positionals) {
        if (a.option().isPresent()) {
            options.add(a.option().get() + "=" + value);
        } else {
            positionals.add(value);
        }
    }

    private static String cut(String s) {
        return s.length() > 64 ? s.substring(0, 64) + "…" : s;
    }

    private static String text(Arg a, Object v) {
        long max = a.kind() == Kind.TEXT ? a.max() : MAX_TEXT;
        if (!(v instanceof String s) || s.isEmpty() || s.length() > max || !s.chars().allMatch(c -> c >= 0x20
                && c != 0x7f)) {
            throw new IllegalArgumentException("'" + a.name() + "': give a text of 1 to " + max
                    + " characters, without control characters");
        }
        return s;
    }

    private static String duration(Arg a, Object v) {
        Optional<Duration> d = v instanceof String s && DURATION.matcher(s).matches() ? Optional.of(ValueText.duration(s))
                : Optional.empty();
        if (d.isEmpty()) {
            throw new IllegalArgumentException("'" + a.name() + "': give a duration, such as 500ms, 3s, 2m or 1h");
        }
        if (a.max() > 0 && (d.get().compareTo(Duration.ofSeconds(a.min())) < 0
                || d.get().compareTo(Duration.ofSeconds(a.max())) > 0)) {
            throw new IllegalArgumentException("'" + a.name() + "': give " + a.min() + "s to " + a.max() + "s");
        }
        return (String) v;
    }

    private static long integer(Arg a, Object v) {
        if (!(v instanceof Long n) || n < a.min() || n > a.max()) {
            throw new IllegalArgumentException("'" + a.name() + "': give an integer from " + a.min() + " to "
                    + a.max());
        }
        return n;
    }

    private static List<?> list(Arg a, Object v) {
        if (!(v instanceof List<?> list) || list.size() < a.min() || list.size() > a.max()) {
            throw new IllegalArgumentException("'" + a.name() + "': give a list of " + a.min() + " to " + a.max()
                    + " items");
        }
        return list;
    }
}
