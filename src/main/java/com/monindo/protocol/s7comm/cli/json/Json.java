package com.monindo.protocol.s7comm.cli.json;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * Writes JSON text from maps, lists, strings, numbers, booleans and {@code null}. The text is always valid UTF-16 that
 * encodes as valid UTF-8: control characters, and surrogates that are not a pair, are escaped. Text from a device goes
 * into a string value, never into a key that the CLI did not choose.
 */
public final class Json {

    private static final int MAX_DEPTH = 64;

    /**
     * JSON text that the writer copies as it is. Only text that a JSON writer made may go in; the writer does not
     * check it.
     *
     * @param json the JSON text of one value
     */
    public record Raw(String json) {

        /**
         * Checks the text.
         *
         * @throws NullPointerException if {@code json} is {@code null}
         */
        public Raw {
            java.util.Objects.requireNonNull(json, "json");
        }
    }

    private Json() {
    }

    /**
     * The JSON text of a value.
     *
     * @param value a {@link Map} with {@link String} keys (written in its iteration order), a {@link List}, a
     *        {@link String}, a {@link Boolean}, an {@link Integer}, {@link Long}, {@link BigInteger} or
     *        {@link BigDecimal}, a finite {@link Double}, a {@link Raw}, or {@code null}
     * @param pretty two-space indentation and one member per line, else the shortest text on one line
     * @return the JSON text, without a final newline
     * @throws IllegalArgumentException for another type, a key that is not a string, a number that is not finite,
     *         or nesting deeper than 64
     */
    public static String write(Object value, boolean pretty) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, pretty, 0);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object value, boolean pretty, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("JSON nesting deeper than " + MAX_DEPTH);
        }
        switch (value) {
            case null -> sb.append("null");
            case String s -> string(sb, s);
            case Raw r -> sb.append(r.json());
            case Boolean b -> sb.append(b.booleanValue());
            case Integer i -> sb.append(i.intValue());
            case Long l -> sb.append(l.longValue());
            case BigInteger i -> sb.append(i);
            case BigDecimal d -> sb.append(d.toString());
            case Double d -> {
                if (d.isNaN() || d.isInfinite()) {
                    throw new IllegalArgumentException("JSON has no " + d);
                }
                sb.append(d.doubleValue());
            }
            case Map<?, ?> m -> object(sb, m, pretty, depth);
            case List<?> l -> array(sb, l, pretty, depth);
            default -> throw new IllegalArgumentException("not a JSON value: " + value.getClass().getName());
        }
    }

    private static void object(StringBuilder sb, Map<?, ?> map, boolean pretty, int depth) {
        if (map.isEmpty()) {
            sb.append("{}");
            return;
        }
        sb.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (!(e.getKey() instanceof String key)) {
                throw new IllegalArgumentException("a JSON key must be a string");
            }
            if (!first) {
                sb.append(',');
            }
            first = false;
            newline(sb, pretty, depth + 1);
            string(sb, key);
            sb.append(pretty ? ": " : ":");
            write(sb, e.getValue(), pretty, depth + 1);
        }
        newline(sb, pretty, depth);
        sb.append('}');
    }

    private static void array(StringBuilder sb, List<?> list, boolean pretty, int depth) {
        if (list.isEmpty()) {
            sb.append("[]");
            return;
        }
        sb.append('[');
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            newline(sb, pretty, depth + 1);
            write(sb, list.get(i), pretty, depth + 1);
        }
        newline(sb, pretty, depth);
        sb.append(']');
    }

    private static void newline(StringBuilder sb, boolean pretty, int depth) {
        if (pretty) {
            sb.append('\n').append("  ".repeat(depth));
        }
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    boolean pair = Character.isHighSurrogate(c) && i + 1 < s.length()
                            && Character.isLowSurrogate(s.charAt(i + 1));
                    if (pair) {
                        sb.append(c).append(s.charAt(++i));
                    } else if (c < 0x20 || c == 0x7f || Character.isSurrogate(c) || c == '\u2028' || c == '\u2029') {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
