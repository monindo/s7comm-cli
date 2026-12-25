package com.monindo.protocol.s7comm.cli.command;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** The JUnit XML report of a checkout, for a build server: one test case for each step. */
final class JunitReport {

    private JunitReport() {
    }

    /** One test suite. Every text of a device or of the plan is escaped. */
    static String of(String suite, Instant started, List<CheckoutCommand.Outcome> outcomes) {
        long errors = outcomes.stream().filter(CheckoutCommand.Outcome::error).count();
        long failures = outcomes.stream().filter(o -> !o.passed() && !o.error()).count();
        double time = outcomes.stream().mapToDouble(CheckoutCommand.Outcome::seconds).sum();
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<testsuite name=\"")
                .append(text(suite)).append("\" tests=\"").append(outcomes.size()).append("\" failures=\"")
                .append(failures).append("\" errors=\"").append(errors).append("\" skipped=\"0\" time=\"")
                .append(seconds(time)).append("\" timestamp=\"").append(started).append("\">\n");
        for (CheckoutCommand.Outcome o : outcomes) {
            sb.append("  <testcase classname=\"").append(text(suite)).append("\" name=\"").append(text(o.step()))
                    .append("\" time=\"").append(seconds(o.seconds())).append('"');
            if (o.passed()) {
                sb.append("/>\n");
            } else {
                sb.append("><").append(o.error() ? "error" : "failure").append(" message=\"").append(text(o.detail()))
                        .append("\"/></testcase>\n");
            }
        }
        return sb.append("</testsuite>\n").toString();
    }

    private static String seconds(double s) {
        return String.format(Locale.ROOT, "%.3f", s);
    }

    /** Text for an XML attribute: escaped, with a question mark for each character that XML 1.0 refuses. */
    static String text(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(c -> {
            switch (c) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '&' -> sb.append("&amp;");
                case '"' -> sb.append("&quot;");
                default -> sb.appendCodePoint(c == '\t' || c == '\n' || c == '\r' || c >= 0x20 && c <= 0xD7FF
                        || c >= 0xE000 && c <= 0xFFFD || c >= 0x10000 ? c : '?');
            }
        });
        return sb.toString();
    }
}
