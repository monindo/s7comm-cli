package com.monindo.protocol.s7comm.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.S7Value;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collections;
import org.junit.jupiter.api.Test;

/** The test values of {@code probe-write}. */
class ProbeValuesTest {

    private static Object other(S7Type type, Object now) {
        return ProbeValues.test(S7Value.of(type, now)).map(v -> v.elements().get(0)).orElse(null);
    }

    @Test
    void integersStayInTheirType() {
        assertThat(other(S7Type.INT, 7L)).isEqualTo(8L);
        assertThat(other(S7Type.SINT, 127L)).isEqualTo(126L);
        assertThat(other(S7Type.INT, 32_767L)).isEqualTo(32_766L);
        assertThat(other(S7Type.DINT, 0x7FFFFFFFL)).isEqualTo(0x7FFFFFFEL);
        assertThat(other(S7Type.LINT, Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE - 1);
        assertThat(other(S7Type.USINT, 255L)).isEqualTo(254L);
        assertThat(other(S7Type.UINT, 65_535L)).isEqualTo(65_534L);
        assertThat(other(S7Type.UDINT, 0xFFFFFFFFL)).isEqualTo(0xFFFFFFFEL);
        assertThat(other(S7Type.ULINT, -1L)).isEqualTo(-2L);
        assertThat(other(S7Type.WORD, 0x10L)).isEqualTo(0x11L);
        assertThat(other(S7Type.BOOL, true)).isEqualTo(false);
    }

    @Test
    void numbersThatCannotShowTheDifferenceAreNotWritten() {
        assertThat(other(S7Type.REAL, 0.5)).isEqualTo(1.5);
        assertThat(other(S7Type.REAL, 1e20)).isNull();
        assertThat(other(S7Type.LREAL, 1e300)).isNull();
        assertThat(other(S7Type.LREAL, 2.0)).isEqualTo(3.0);
        assertThat(other(S7Type.REAL, Double.NaN)).isNull();
        assertThat(other(S7Type.LREAL, Double.POSITIVE_INFINITY)).isNull();
    }

    @Test
    void textsKeepTheirLength() {
        assertThat(other(S7Type.STRING, "pump")).isEqualTo("pumA");
        assertThat(other(S7Type.STRING, "A")).isEqualTo("B");
        assertThat(other(S7Type.WSTRING, "")).isEqualTo("*");
        assertThat(other(S7Type.CHAR, "x")).isEqualTo("A");
    }

    @Test
    void timesMoveByOneStep() {
        assertThat(other(S7Type.TIME, Duration.ofMillis(5))).isEqualTo(Duration.ofMillis(6));
        assertThat(other(S7Type.TIME, Duration.ofMillis(Integer.MAX_VALUE))).isEqualTo(Duration.ofMillis(Integer.MAX_VALUE - 1));
        assertThat(other(S7Type.LTIME, Duration.ofSeconds(1))).isEqualTo(Duration.ofMillis(999));
        assertThat(other(S7Type.S5TIME, Duration.ofSeconds(1))).isEqualTo(Duration.ofMillis(1_010));
        assertThat(other(S7Type.S5TIME, Duration.ofSeconds(20))).isNull();
        assertThat(other(S7Type.DATE, LocalDate.of(2026, 12, 31))).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(other(S7Type.TIME_OF_DAY, LocalTime.of(23, 59, 59))).isEqualTo(LocalTime.MIDNIGHT);
        LocalDateTime t = LocalDateTime.of(2026, 1, 1, 0, 0);
        for (S7Type type : new S7Type[] {S7Type.DATE_AND_TIME, S7Type.LDT, S7Type.DTL}) {
            assertThat(other(type, t)).isEqualTo(t.plusSeconds(1));
        }
        assertThat(other(S7Type.DATE_AND_TIME, LocalDateTime.of(2089, 12, 31, 23, 59, 59)))
                .isEqualTo(LocalDateTime.of(2089, 12, 31, 23, 59, 58));
    }

    @Test
    void onlyTheFirstElementsOfAnArrayMove() {
        S7Value now = S7Value.of(S7Type.INT, Collections.nCopies(12, 1L));
        S7Value test = ProbeValues.test(now).orElseThrow();
        assertThat(test.elements().subList(0, 10)).containsOnly(2L);
        assertThat(test.elements().subList(10, 12)).containsOnly(1L);
        assertThat(ProbeValues.madeOf(S7Value.of(S7Type.INT, 1L, 2L), S7Value.of(S7Type.INT, 1L, 1L),
                S7Value.of(S7Type.INT, 2L, 2L))).isTrue();
        assertThat(ProbeValues.madeOf(S7Value.of(S7Type.INT, 1L, 3L), S7Value.of(S7Type.INT, 1L, 1L),
                S7Value.of(S7Type.INT, 2L, 2L))).isFalse();
        assertThat(ProbeValues.madeOf(now, S7Value.of(S7Type.INT, 1L), test)).isFalse();
    }

    @Test
    void aDataBlockOfAnotherKindIsNotOrdinary() {
        for (int language = 0; language <= 0xFF; language++) {
            assertThat(ProbeWriteCommand.ordinary(new com.monindo.protocol.s7comm.BlockEntry(
                    com.monindo.protocol.s7comm.BlockType.DB, 1, 0, language))).isEqualTo(language == 0 || language == 5);
        }
    }
}
