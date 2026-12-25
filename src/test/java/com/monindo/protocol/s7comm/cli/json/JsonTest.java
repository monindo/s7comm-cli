package com.monindo.protocol.s7comm.cli.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The JSON writer: every value type, escapes, layout and refusals. */
class JsonTest {

    @Test
    void writesEveryValueType() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("s", "text");
        m.put("t", true);
        m.put("i", 7);
        m.put("l", 1L << 40);
        m.put("bi", BigInteger.TEN.pow(30));
        m.put("bd", new BigDecimal("21.50"));
        m.put("d", 0.5);
        m.put("n", null);
        m.put("a", Arrays.asList(1, null, "x"));
        m.put("e", List.of());
        m.put("o", Map.of());
        assertThat(Json.write(m, false)).isEqualTo("{\"s\":\"text\",\"t\":true,\"i\":7,\"l\":1099511627776,"
                + "\"bi\":1000000000000000000000000000000,\"bd\":21.50,\"d\":0.5,\"n\":null,\"a\":[1,null,\"x\"],"
                + "\"e\":[],\"o\":{}}");
    }

    @Test
    void prettyUsesTwoSpaces() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("a", List.of(1, 2));
        m.put("b", Map.of("c", "d"));
        assertThat(Json.write(m, true)).isEqualTo("{\n  \"a\": [\n    1,\n    2\n  ],\n  \"b\": {\n    \"c\": \"d\"\n  }\n}");
    }

    @Test
    void escapesControlCharactersAndLoneSurrogates() {
        String text = "q\" b\\ n\n r\r t\t c\u0001 del\u007f ls\u2028 ps\u2029 pair\uD83D\uDE00 lone\uD83D end\uDE00";
        assertThat(Json.write(text, false)).isEqualTo("\"q\\\" b\\\\ n\\n r\\r t\\t c\\u0001 del\\u007f ls\\u2028 "
                + "ps\\u2029 pair\uD83D\uDE00 lone\\ud83d end\\ude00\"");
        assertThat(Json.write("\uD83D", false)).isEqualTo("\"\\ud83d\"");
    }

    @Test
    void refusesWhatJsonCannotHold() {
        assertThatThrownBy(() -> Json.write(Double.NaN, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.write(Double.POSITIVE_INFINITY, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.write(new Object(), false)).hasMessageStartingWith("not a JSON value");
        Map<Object, Object> key = new HashMap<>();
        key.put(1, "x");
        assertThatThrownBy(() -> Json.write(key, false)).hasMessage("a JSON key must be a string");
        List<Object> deep = new ArrayList<>();
        List<Object> inner = deep;
        for (int i = 0; i < 70; i++) {
            List<Object> next = new ArrayList<>();
            inner.add(next);
            inner = next;
        }
        assertThatThrownBy(() -> Json.write(deep, false)).hasMessage("JSON nesting deeper than 64");
    }
}
