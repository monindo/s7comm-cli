package com.monindo.protocol.s7comm.cli.output;

/**
 * Text from a device or a file, made safe for a terminal: control characters and line separators are escaped, so
 * that a name cannot move the cursor, clear the screen or add a line.
 */
public final class Text {

    private Text() {
    }

    /**
     * The text with each control character as an escape: {@code \n}, {@code \t}, {@code \r}, or
     * {@code \}{@code u00XX}. A backslash stays as it is.
     *
     * @param text the text, or {@code null}
     * @return the escaped text; {@code null} gives an empty text
     */
    public static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String e = switch (c) {
                case '\n' -> "\\n";
                case '\r' -> "\\r";
                case '\t' -> "\\t";
                default -> c < 0x20 || (c >= 0x7f && c < 0xa0) || c == '\u2028' || c == '\u2029'
                        || (Character.isSurrogate(c) && !pair(text, i))
                        ? String.format("\\u%04x", (int) c) : null;
            };
            if (e != null && sb == null) {
                sb = new StringBuilder(text.length() + 8).append(text, 0, i);
            }
            if (sb != null) {
                if (e != null) {
                    sb.append(e);
                } else {
                    sb.append(c);
                }
            }
        }
        return sb == null ? text : sb.toString();
    }

    private static boolean pair(String s, int i) {
        char c = s.charAt(i);
        if (Character.isHighSurrogate(c)) {
            return i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1));
        }
        return i > 0 && Character.isHighSurrogate(s.charAt(i - 1));
    }

    /**
     * A message on one line: escaped, and cut to 300 characters.
     *
     * @param message the message, or {@code null}
     * @return the line
     */
    public static String oneLine(String message) {
        String m = escape(message == null ? "" : message.strip());
        return m.length() > 300 ? m.substring(0, 300) + "…" : m;
    }
}
