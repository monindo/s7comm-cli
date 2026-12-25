package com.monindo.protocol.s7comm.cli;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Values as text on the command line and in the output. */
public final class ValueText {

    private static final Pattern DURATION = Pattern.compile("(-?[0-9]{1,18})(ns|us|ms|s|m|h)");

    private ValueText() {
    }

    /** The value of an address from the words of the command line, one for each element. */
    public static S7Value parse(S7Address address, List<String> words) {
        return parse(address.toString(), address.type(), address.count(), words);
    }

    /** The value of a variable from the words of the command line, one for each element. */
    public static S7Value parse(String name, S7Type type, int count, List<String> words) {
        if (words.size() != count) {
            throw new CliException(ExitCode.USAGE, name + " needs " + count + " value(s), not "
                    + words.size());
        }
        List<Object> elements = new ArrayList<>();
        for (String word : words) {
            try {
                elements.add(element(type, word));
            } catch (NumberFormatException | DateTimeParseException e) {
                throw new CliException(ExitCode.USAGE, "not a " + type + ": " + word);
            }
        }
        return S7Value.of(type, elements);
    }

    private static Object element(S7Type type, String word) {
        return switch (type) {
            case BOOL -> switch (word) {
                case "true", "1", "on" -> true;
                case "false", "0", "off" -> false;
                default -> throw new NumberFormatException();
            };
            case REAL, LREAL -> Double.valueOf(word);
            case CHAR, WCHAR, STRING, WSTRING -> word;
            case S5TIME, TIME, LTIME, TIMER -> word.startsWith("PT") || word.startsWith("-PT")
                    ? Duration.parse(word) : duration(word); // The first form is the one of the output.
            case DATE -> LocalDate.parse(word);
            case TIME_OF_DAY, LTIME_OF_DAY -> LocalTime.parse(word);
            case DATE_AND_TIME, LDT, DTL -> LocalDateTime.parse(word);
            case ULINT, LWORD -> word.startsWith("0x") ? Long.parseUnsignedLong(word.substring(2), 16)
                    : Long.parseUnsignedLong(word);
            default -> Long.decode(word);
        };
    }

    /** A duration such as {@code 250ms}, {@code 2s} or {@code 5m}. */
    public static Duration duration(String word) {
        Matcher m = DURATION.matcher(word);
        if (!m.matches()) {
            throw new NumberFormatException("a duration has a unit: 250ms, 2s, 5m");
        }
        long n = Long.parseLong(m.group(1));
        try {
            return switch (m.group(2)) {
                case "ns" -> Duration.ofNanos(n);
                case "us" -> Duration.ofNanos(Math.multiplyExact(n, 1_000));
                case "ms" -> Duration.ofMillis(n);
                case "s" -> Duration.ofSeconds(n);
                case "m" -> Duration.ofMinutes(n);
                default -> Duration.ofHours(n);
            };
        } catch (ArithmeticException e) {
            throw new NumberFormatException("the duration is too long");
        }
    }

    /** A value for JSON: a number, a boolean, a text, or a list of them for an array. */
    public static Object json(S7Address address, S7Value value) {
        return json(address.count(), value);
    }

    /** As {@link #json(S7Address, S7Value)}, for a number of elements. */
    public static Object json(int count, S7Value value) {
        List<Object> all = value.elements().stream().map(e -> json(value.type(), e)).toList();
        return count == 1 ? all.get(0) : all;
    }

    private static Object json(S7Type type, Object e) {
        return switch (e) {
            case Boolean b -> b;
            case Long n when type == S7Type.ULINT || type == S7Type.LWORD ->
                    new java.math.BigInteger(Long.toUnsignedString(n));
            case Long n -> n;
            case Double d when d.isNaN() || d.isInfinite() -> d.toString(); // JSON has no such numbers.
            case Double d when type == S7Type.REAL -> new java.math.BigDecimal(Float.toString(d.floatValue()));
            case Double d -> d;
            default -> e.toString();
        };
    }

    /** A value for a person. */
    public static String text(S7Address address, S7Value value) {
        return text(address.count(), value);
    }

    /** As {@link #text(S7Address, S7Value)}, for a number of elements. */
    public static String text(int count, S7Value value) {
        Object j = json(count, value);
        return j instanceof List<?> l ? String.join(" ", l.stream().map(Object::toString).toList()) : j.toString();
    }
}
