package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Data;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The test values of {@code probe-write}: close to the present value, and always another one. */
final class ProbeValues {

    /** The most elements of an array that move. The others are written as they are. */
    static final int MOVED = 10;
    private static final Duration TEN_SECONDS = Duration.ofSeconds(10);
    private static final LocalDate LAST_DATE = LocalDate.of(2089, 12, 30);

    private ProbeValues() {
    }

    /** The value to write, or empty when no value close to the present one is sure. */
    static Optional<S7Value> test(S7Value now) {
        if (!now.isFinite()) {
            return Optional.empty(); // Also after the elements that move: the client refuses to write it.
        }
        List<Object> all = new ArrayList<>(now.elements());
        for (int i = 0; i < Math.min(MOVED, all.size()); i++) {
            Object other = other(now.type(), all.get(i));
            if (other == null) {
                return Optional.empty();
            }
            all.set(i, other);
        }
        try {
            S7Value v = S7Value.of(now.type(), all);
            return v.equals(now) ? Optional.empty() : Optional.of(v);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static Object other(S7Type type, Object e) {
        return switch (e) {
            case Boolean b -> !b;
            case Long n -> integer(type, n);
            case Double d when d.isNaN() || d.isInfinite() -> null;
            case Double d when type == S7Type.REAL -> Float.compare((float) (d + 1), d.floatValue()) == 0 ? null
                    : Double.valueOf((float) (d + 1));
            case Double d -> Double.compare(d + 1, d) == 0 ? null : d + 1;
            case String s -> s.isEmpty() ? "*" : s.substring(0, s.length() - 1) + (s.endsWith("A") ? "B" : "A");
            case Duration d when type == S7Type.S5TIME -> d.compareTo(TEN_SECONDS.minusMillis(10)) < 0 ? d.plusMillis(10)
                    : null; // A longer one has steps of 100 ms or more.
            case Duration d when type == S7Type.TIME -> d.toMillis() == Integer.MAX_VALUE ? d.minusMillis(1) : d.plusMillis(1);
            case Duration d -> d.isNegative() ? d.plusMillis(1) : d.minusMillis(1);
            case LocalDate d -> d.isAfter(LAST_DATE) ? d.minusDays(1) : d.plusDays(1);
            case LocalTime t -> t.plusSeconds(1);
            case LocalDateTime t -> t.toLocalDate().isAfter(LAST_DATE) ? t.minusSeconds(1) : t.plusSeconds(1);
            default -> null;
        };
    }

    /**
     * Whether a write of the same value gives the same octets. Some types have several forms of one value: a program can hold
     * another one than the client writes, and the way back would change it.
     *
     * @param octets the octets of the CPU; only the last ones count, one element after the other
     */
    static boolean sameForm(S7Value now, S7Data octets) {
        int size = switch (now.type()) {
            case S5TIME -> 2;
            case DATE_AND_TIME -> 8;
            case DTL -> 12;
            default -> 0;
        };
        int start = octets.length() - size * now.count();
        for (int i = 0; i < now.count() && size > 0; i++) {
            if (start < 0 || !form(now.elements().get(i), now.type(), octets.slice(start + i * size, size))) {
                return false;
            }
        }
        return true;
    }

    private static boolean form(Object value, S7Type type, S7Data o) {
        if (type == S7Type.S5TIME) {
            long word = o.unsigned(0, 2);
            // The base 0 has steps of 10 ms. A larger base is the only form of a value of 100 steps or more.
            return word >> 14 == 0 && (word >> 12 == 0 || (word & 0xFFF) >= 0x100);
        }
        // Sunday is 1.
        int weekday = ((LocalDateTime) value).getDayOfWeek().getValue() % 7 + 1;
        return weekday == (type == S7Type.DTL ? o.unsigned(4, 1) : o.unsigned(7, 1) & 0xF);
    }

    private static Object integer(S7Type type, long n) {
        return switch (type) {
            case BYTE, WORD, DWORD, LWORD -> n ^ 1;
            case SINT -> n == Byte.MAX_VALUE ? n - 1 : n + 1;
            case INT -> n == Short.MAX_VALUE ? n - 1 : n + 1;
            case DINT -> n == Integer.MAX_VALUE ? n - 1 : n + 1;
            case LINT -> n == Long.MAX_VALUE ? n - 1 : n + 1;
            case USINT -> n == 0xFF ? n - 1 : n + 1;
            case UINT -> n == 0xFFFF ? n - 1 : n + 1;
            case UDINT -> n == 0xFFFFFFFFL ? n - 1 : n + 1;
            case ULINT -> n == -1 ? n - 1 : n + 1; // All bits set: the largest one.
            default -> null;
        };
    }

    /** Whether each element is the one before, or the one of the test: then only this run changed the value. */
    static boolean madeOf(S7Value now, S7Value before, S7Value test) {
        if (now.type() != before.type() || now.count() != before.count()) {
            return false;
        }
        for (int i = 0; i < now.count(); i++) {
            Object e = now.elements().get(i);
            if (!e.equals(before.elements().get(i)) && !e.equals(test.elements().get(i))) {
                return false;
            }
        }
        return true;
    }
}
