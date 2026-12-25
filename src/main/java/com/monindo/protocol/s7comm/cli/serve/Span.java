package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Type;

/**
 * The part of the memory that an address covers: bits, or timers or counters.
 *
 * @param area  the area
 * @param block the data block, or 0
 * @param first the first one
 * @param end   the one after the last one
 */
record Span(S7Area area, int block, long first, long end) {

    static Span of(S7Address a) {
        if (a.area().numbered()) {
            return new Span(a.area(), 0, a.start(), (long) a.start() + a.count());
        }
        long first = a.start() * 8L + a.bit();
        return new Span(a.area(), a.dataBlock(), first, first + (a.type() == S7Type.BOOL ? a.count() : a.octets() * 8L));
    }

    boolean sameArea(Span other) {
        return area == other.area && block == other.block;
    }

    boolean overlaps(Span other) {
        return sameArea(other) && first < other.end && other.first < end;
    }
}
