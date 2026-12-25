package com.monindo.protocol.s7comm.cli.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonReaderTest {

    @Test
    void readsEveryKindOfValue() throws JsonException {
        Object v = JsonReader.read(" {\"a\": [1, -2, 3.5, 1e3, 12345678901234567890, true, false, null],"
                + " \"b\": \"x\\\"\\\\\\/\\b\\f\\n\\r\\t\\u00e9\\ud83d\\ude00\", \"c\": {}} ");
        Map<?, ?> m = (Map<?, ?>) v;
        assertThat(m.get("a")).isEqualTo(Arrays.asList(1L, -2L, new BigDecimal("3.5"), new BigDecimal("1e3"),
                new BigInteger("12345678901234567890"), true, false, null));
        assertThat(m.get("b")).isEqualTo("x\"\\/\b\f\n\r\té😀");
        assertThat((Map<?, ?>) m.get("c")).isEmpty();
        assertThat(JsonReader.read("[]")).isEqualTo(List.of());
        assertThat(JsonReader.read("\"\"")).isEqualTo("");
        assertThat(JsonReader.read("0")).isEqualTo(0L);
        assertThat(JsonReader.readObject("{\"k\":1}")).containsEntry("k", 1L);
    }

    @Test
    void refusesWhatIsNotOneValidValue() {
        for (String bad : List.of("", " ", "{", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "{1:2}", "[1 2]", "01", "1.",
                "1e", "-", "+1", ".5", "tru", "nul", "\"abc", "\"\\x\"", "\"\\u12\"", "\"\\u12g4\"", "\"\\ud800\"",
                "\"\\udc00x\"", "\"a\nb\"", "1 2", "{\"a\":1,\"a\":2}", "\uFEFF{}", "[1]x", "'a'", "NaN",
                "\"\\ud800\\u0041\"")) {
            assertThatThrownBy(() -> JsonReader.read(bad)).as(bad).isInstanceOf(JsonException.class);
        }
        assertThatThrownBy(() -> JsonReader.readObject("[]")).isInstanceOf(JsonException.class)
                .hasMessageStartingWith("the document is not an object");
    }

    @Test
    void appliesItsBounds() {
        JsonReader.Limits small = new JsonReader.Limits(100, 3, 10, 5);
        assertThatThrownBy(() -> JsonReader.read("[[[[1]]]]", small)).hasMessageContaining("nesting");
        assertThatThrownBy(() -> JsonReader.read("[1,2,3,4,5,6,7,8,9,10,11]", small)).hasMessageContaining("values");
        assertThatThrownBy(() -> JsonReader.read("\"abcdef\"", small)).hasMessageContaining("string");
        assertThatThrownBy(() -> JsonReader.read(" ".repeat(101), small)).hasMessageContaining("longer");
        assertThatThrownBy(() -> JsonReader.read("1".repeat(JsonReader.MAX_NUMBER_CHARS + 1)))
                .hasMessageContaining("number");
        assertThatThrownBy(() -> JsonReader.read("[".repeat(40) + "]".repeat(40))).isInstanceOf(JsonException.class);
    }

    @Test
    void theMessageHoldsNoTextOfTheInput() {
        assertThatThrownBy(() -> JsonReader.read("{\"secret\": tru}"))
                .isInstanceOfSatisfying(JsonException.class, e -> {
                    assertThat(e.getMessage()).doesNotContain("secret");
                    assertThat(e.offset()).isPositive();
                });
    }

    @Test
    void aNumberWithAHugeExponentIsRefused() throws JsonException {
        // The first does not fit in a BigDecimal; the second would need a gigabyte as plain text.
        for (String n : new String[] {"1e99999999999", "1e999999999", "-1.5E-999999999", "1e2147483647"}) {
            assertThatThrownBy(() -> JsonReader.read(n)).as(n).isInstanceOf(JsonException.class)
                    .hasMessageContaining("exponent");
        }
        assertThat(JsonReader.read("1.7976931348623157e308")).isEqualTo(new BigDecimal("1.7976931348623157e308"));
        assertThat(JsonReader.read("4.9e-324")).isEqualTo(new BigDecimal("4.9e-324"));
    }
}
