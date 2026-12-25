package com.monindo.protocol.s7comm.cli.json;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads RFC 8259 JSON text into maps, lists, strings, numbers, booleans and {@code null}, within bounds. The reader
 * does not trust its input: the CLI reads its own files (cache, skills manifest, state files) and, later, JSON-RPC
 * messages. It refuses a document over a limit, a duplicate key, a lone surrogate, a byte order mark and content after
 * the value. It fails only with {@link JsonException}. Thread-safe: it holds no state between calls.
 *
 * <p>Objects become {@link LinkedHashMap}s with the order of the text; arrays become {@link ArrayList}s; an integer
 * becomes a {@link Long}, or a {@link BigInteger} when it does not fit; a number with a fraction or an exponent becomes
 * a {@link BigDecimal}.
 */
public final class JsonReader {

    /** The characters of one number at most. */
    public static final int MAX_NUMBER_CHARS = 64;
    /** The decimal places, or the zeros at the end, of one number at most: more than a 64-bit float needs. */
    private static final int MAX_SCALE = 1_000;

    /**
     * The bounds of one document.
     *
     * @param maxChars the characters of the document, 1 or more
     * @param maxDepth the nesting of objects and arrays, 1 or more
     * @param maxNodes the JSON values, 1 or more
     * @param maxStringLength the characters of one string or key, 1 or more
     */
    public record Limits(int maxChars, int maxDepth, int maxNodes, int maxStringLength) {

        /** The bounds of the design: 1 MiB, depth 32, 100 000 values, strings of 256 KiB. */
        public static final Limits DEFAULT = new Limits(1 << 20, 32, 100_000, 256 * 1024);

        /**
         * Checks the bounds.
         *
         * @throws IllegalArgumentException if a bound is less than 1
         */
        public Limits {
            if (maxChars < 1 || maxDepth < 1 || maxNodes < 1 || maxStringLength < 1) {
                throw new IllegalArgumentException("every JSON limit must be 1 or more");
            }
        }
    }

    private final String text;
    private final Limits limits;
    private int pos;
    private int nodes;

    private JsonReader(String text, Limits limits) {
        this.text = text;
        this.limits = limits;
    }

    /**
     * Reads one document with the default bounds.
     *
     * @param text the JSON text
     * @return the value: a map, a list, a string, a number, a boolean, or {@code null}
     * @throws JsonException if the text is not one valid JSON value, or exceeds a bound
     */
    public static Object read(String text) throws JsonException {
        return read(text, Limits.DEFAULT);
    }

    /**
     * Reads one document.
     *
     * @param text the JSON text
     * @param limits the bounds
     * @return the value: a map, a list, a string, a number, a boolean, or {@code null}
     * @throws JsonException if the text is not one valid JSON value, or exceeds a bound
     */
    public static Object read(String text, Limits limits) throws JsonException {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(limits, "limits");
        if (text.length() > limits.maxChars()) {
            throw new JsonException("the document is longer than " + limits.maxChars() + " characters", 0);
        }
        JsonReader r = new JsonReader(text, limits);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            throw new JsonException("a byte order mark is not allowed", 0);
        }
        r.space();
        Object value = r.value(1);
        r.space();
        if (r.pos != text.length()) {
            throw new JsonException("content after the value", r.pos);
        }
        return value;
    }

    /**
     * Reads one document that must be an object.
     *
     * @param text the JSON text
     * @return the object
     * @throws JsonException if the text is not one valid JSON object, or exceeds a bound
     */
    public static Map<String, Object> readObject(String text) throws JsonException {
        return readObject(text, Limits.DEFAULT);
    }

    /**
     * Reads one document that must be an object, within bounds.
     *
     * @param text the JSON text
     * @param limits the bounds
     * @return the object
     * @throws JsonException if the text is not one valid JSON object, or exceeds a bound
     */
    public static Map<String, Object> readObject(String text, Limits limits) throws JsonException {
        Object value = read(text, limits);
        if (!(value instanceof Map<?, ?>)) {
            throw new JsonException("the document is not an object", 0);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) value;
        return map;
    }

    private Object value(int depth) throws JsonException {
        if (++nodes > limits.maxNodes()) {
            throw new JsonException("more than " + limits.maxNodes() + " values", pos);
        }
        if (pos >= text.length()) {
            throw new JsonException("a value is missing", pos);
        }
        char c = text.charAt(pos);
        return switch (c) {
            case '{' -> object(depth);
            case '[' -> array(depth);
            case '"' -> string();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> {
                if (c == '-' || (c >= '0' && c <= '9')) {
                    yield number();
                }
                throw new JsonException("unexpected character", pos);
            }
        };
    }

    private Map<String, Object> object(int depth) throws JsonException {
        checkDepth(depth);
        pos++;
        Map<String, Object> map = new LinkedHashMap<>();
        space();
        if (peek() == '}') {
            pos++;
            return map;
        }
        while (true) {
            space();
            if (peek() != '"') {
                throw new JsonException("a key must be a string", pos);
            }
            int keyAt = pos;
            String key = string();
            space();
            expect(':');
            space();
            Object v = value(depth + 1);
            if (map.containsKey(key)) {
                throw new JsonException("duplicate key", keyAt);
            }
            map.put(key, v);
            space();
            char c = peek();
            pos++;
            if (c == '}') {
                return map;
            }
            if (c != ',') {
                throw new JsonException("expected ',' or '}'", pos - 1);
            }
        }
    }

    private List<Object> array(int depth) throws JsonException {
        checkDepth(depth);
        pos++;
        List<Object> list = new ArrayList<>();
        space();
        if (peek() == ']') {
            pos++;
            return list;
        }
        while (true) {
            space();
            list.add(value(depth + 1));
            space();
            char c = peek();
            pos++;
            if (c == ']') {
                return list;
            }
            if (c != ',') {
                throw new JsonException("expected ',' or ']'", pos - 1);
            }
        }
    }

    private void checkDepth(int depth) throws JsonException {
        if (depth > limits.maxDepth()) {
            throw new JsonException("nesting deeper than " + limits.maxDepth(), pos);
        }
    }

    private String string() throws JsonException {
        int start = pos;
        pos++;
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= text.length()) {
                throw new JsonException("a string is not closed", start);
            }
            char c = text.charAt(pos++);
            if (c == '"') {
                break;
            }
            if (c == '\\') {
                c = escape();
            } else if (c < 0x20) {
                throw new JsonException("a control character must be escaped", pos - 1);
            }
            sb.append(c);
            if (sb.length() > limits.maxStringLength()) {
                throw new JsonException("a string is longer than " + limits.maxStringLength() + " characters", start);
            }
        }
        checkSurrogates(sb, start);
        return sb.toString();
    }

    private char escape() throws JsonException {
        if (pos >= text.length()) {
            throw new JsonException("an escape is not complete", pos);
        }
        char e = text.charAt(pos++);
        return switch (e) {
            case '"' -> '"';
            case '\\' -> '\\';
            case '/' -> '/';
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case 'u' -> {
                if (pos + 4 > text.length()) {
                    throw new JsonException("a \\u escape needs four hexadecimal digits", pos);
                }
                int v = 0;
                for (int i = 0; i < 4; i++) {
                    int d = Character.digit(text.charAt(pos + i), 16);
                    if (d < 0) {
                        throw new JsonException("a \\u escape needs four hexadecimal digits", pos);
                    }
                    v = v * 16 + d;
                }
                pos += 4;
                yield (char) v;
            }
            default -> throw new JsonException("unknown escape", pos - 1);
        };
    }

    private static void checkSurrogates(CharSequence s, int at) throws JsonException {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                    i++;
                    continue;
                }
                throw new JsonException("a lone surrogate", at);
            }
            if (Character.isLowSurrogate(c)) {
                throw new JsonException("a lone surrogate", at);
            }
        }
    }

    private Object number() throws JsonException {
        int start = pos;
        if (peek() == '-') {
            pos++;
        }
        if (peek() == '0') {
            pos++;
        } else if (isDigit(peek())) {
            digits();
        } else {
            throw new JsonException("a number needs a digit", pos);
        }
        boolean integer = true;
        if (peek() == '.') {
            integer = false;
            pos++;
            if (!isDigit(peek())) {
                throw new JsonException("a fraction needs a digit", pos);
            }
            digits();
        }
        if (peek() == 'e' || peek() == 'E') {
            integer = false;
            pos++;
            if (peek() == '+' || peek() == '-') {
                pos++;
            }
            if (!isDigit(peek())) {
                throw new JsonException("an exponent needs a digit", pos);
            }
            digits();
        }
        if (pos - start > MAX_NUMBER_CHARS) {
            throw new JsonException("a number is longer than " + MAX_NUMBER_CHARS + " characters", start);
        }
        String n = text.substring(start, pos);
        if (!integer) {
            return decimal(n, start);
        }
        BigInteger big = new BigInteger(n);
        return big.bitLength() < Long.SIZE ? (Object) big.longValue() : big;
    }

    /** A few characters can name a number of a gigabyte of digits: the exponent has a bound too. */
    private static BigDecimal decimal(String n, int start) throws JsonException {
        try {
            BigDecimal d = new BigDecimal(n);
            if (Math.abs((long) d.scale()) <= MAX_SCALE) {
                return d;
            }
        } catch (NumberFormatException e) {
            // The exponent does not fit in 32 bits.
        }
        throw new JsonException("the exponent of a number is out of range", start);
    }

    private void digits() {
        while (pos < text.length() && isDigit(text.charAt(pos))) {
            pos++;
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private Object literal(String word, Object value) throws JsonException {
        if (!text.startsWith(word, pos)) {
            throw new JsonException("unexpected character", pos);
        }
        pos += word.length();
        return value;
    }

    private void expect(char c) throws JsonException {
        if (peek() != c) {
            throw new JsonException("expected '" + c + "'", pos);
        }
        pos++;
    }

    private char peek() {
        return pos < text.length() ? text.charAt(pos) : '\0';
    }

    private void space() {
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                return;
            }
            pos++;
        }
    }
}
