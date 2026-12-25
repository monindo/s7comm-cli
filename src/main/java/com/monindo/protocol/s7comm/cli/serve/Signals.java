package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.S7Type;
import java.util.Set;
import java.util.random.RandomGenerator;

/** The values of the generators. */
final class Signals {

    private static final Set<S7Type> TYPES = Set.of(S7Type.BOOL, S7Type.BYTE, S7Type.WORD, S7Type.DWORD, S7Type.LWORD,
            S7Type.SINT, S7Type.INT, S7Type.DINT, S7Type.LINT, S7Type.USINT, S7Type.UINT, S7Type.UDINT, S7Type.ULINT,
            S7Type.REAL, S7Type.LREAL, S7Type.COUNTER);

    private Signals() {
    }

    /** Whether a generator can give values of a type. */
    static boolean fits(S7Type type) {
        return TYPES.contains(type);
    }

    /** The value at step {@code n}, as a word of the type. */
    static String word(ServeConfig.Source.Generated g, S7Type type, long n, RandomGenerator random) {
        double span = g.max() - g.min();
        double v = switch (g.signal()) {
            case SINE -> g.min() + span * (1 + Math.sin(2 * Math.PI * (n % g.steps()) / g.steps())) / 2;
            case RAMP -> g.min() + span * (n % g.steps()) / (g.steps() - 1);
            case RANDOM -> g.min() + span * random.nextDouble();
            case TOGGLE -> n % 2 == 0 ? g.min() : g.max();
        };
        return switch (type) {
            case REAL, LREAL -> Double.toString(v);
            case BOOL -> span > 0 ? v > g.min() + span / 2 ? "true" : "false" : v == 0 ? "false" : "true";
            default -> Long.toString(Math.round(v));
        };
    }
}
