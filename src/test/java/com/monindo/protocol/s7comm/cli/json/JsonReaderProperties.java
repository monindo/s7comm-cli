package com.monindo.protocol.s7comm.cli.json;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** The JSON reader against generated input: it reads what the writer writes, and never fails another way. */
class JsonReaderProperties {

    @Property(tries = 300)
    void readsWhatTheWriterWrites(@ForAll("documents") Object value) throws JsonException {
        assertThat(JsonReader.read(Json.write(value, false))).isEqualTo(value);
        assertThat(JsonReader.read(Json.write(value, true))).isEqualTo(value);
    }

    @Property(tries = 2000)
    void anyTextGivesAValueOrAJsonException(@ForAll("noise") String text) {
        try {
            JsonReader.read(text);
        } catch (JsonException e) {
            assertThat(e.getMessage()).isNotBlank();
        }
    }

    @Provide
    Arbitrary<Object> documents() {
        Arbitrary<Object> leaf = Arbitraries.oneOf(Arbitraries.strings().ofMaxLength(20).map(s -> (Object) s),
                Arbitraries.longs().map(l -> (Object) l), Arbitraries.of(true, false).map(b -> (Object) b));
        return Arbitraries.recursive(() -> leaf, inner -> Arbitraries.oneOf(
                inner.list().ofMaxSize(4).map(l -> (Object) List.copyOf(l)),
                Arbitraries.maps(Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(6), inner).ofMaxSize(4)
                        .map(m -> (Object) new LinkedHashMap<>(m))), 0, 4);
    }

    @Provide
    Arbitrary<String> noise() {
        Arbitrary<String> pieces = Arbitraries.of("{", "}", "[", "]", ",", ":", "\"", "\\", "\\u", "d800", "1", "-",
                ".", "e", "true", "null", " ", "\n", "a", "\uFEFF", "\u0001");
        return pieces.list().ofMaxSize(30).map(l -> String.join("", l));
    }
}
