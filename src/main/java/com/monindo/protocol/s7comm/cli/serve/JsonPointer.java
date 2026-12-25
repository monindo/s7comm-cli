package com.monindo.protocol.s7comm.cli.serve;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A JSON pointer (RFC 6901) over the values of the CLI's JSON reader: maps, lists, strings, numbers, booleans. */
final class JsonPointer {

    private JsonPointer() {
    }

    /** Whether the text is a pointer: empty, or {@code /} tokens where {@code ~} is followed by 0 or 1. */
    static boolean valid(String pointer) {
        if (pointer.isEmpty()) {
            return true;
        }
        if (pointer.charAt(0) != '/') {
            return false;
        }
        for (int i = 0; i < pointer.length(); i++) {
            if (pointer.charAt(i) == '~' && (i + 1 >= pointer.length()
                    || pointer.charAt(i + 1) != '0' && pointer.charAt(i + 1) != '1')) {
                return false;
            }
        }
        return true;
    }

    /**
     * The value at the pointer.
     *
     * @param document the document
     * @param pointer a valid pointer
     * @return the value, or empty when the document has nothing there; a JSON {@code null} is empty too
     */
    static Optional<Object> get(Object document, String pointer) {
        Object at = document;
        if (pointer.isEmpty()) {
            return Optional.ofNullable(at);
        }
        for (String raw : pointer.substring(1).split("/", -1)) {
            String token = raw.replace("~1", "/").replace("~0", "~");
            if (at instanceof Map<?, ?> m) {
                at = m.get(token);
            } else if (at instanceof List<?> l && index(token) >= 0 && index(token) < l.size()) {
                at = l.get(index(token));
            } else {
                return Optional.empty();
            }
            if (at == null) {
                return Optional.empty();
            }
        }
        return Optional.of(at);
    }

    private static int index(String token) {
        if (token.isEmpty() || token.length() > 9 || (token.length() > 1 && token.charAt(0) == '0')
                || !token.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return -1;
        }
        return Integer.parseInt(token);
    }
}
