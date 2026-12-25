package com.monindo.protocol.s7comm.cli.output;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OutputTest {

    @Test
    void tablesAlignAndEscapeDeviceText() {
        Table t = new Table("NAME", "N").row("a\u001b[2J", 1).row((Object) null);
        assertThat(t.size()).isEqualTo(2);
        assertThat(t.render().lines()).containsExactly("NAME        N", "a\\u001b[2J  1", "");
    }

    @Test
    void controlCharactersAndLoneSurrogatesAreEscaped() {
        assertThat(Text.escape(null)).isEmpty();
        assertThat(Text.escape("plain")).isEqualTo("plain");
        assertThat(Text.escape("a\n\r\t\u0001\u2028")).isEqualTo("a\\n\\r\\t\\u0001\\u2028");
        assertThat(Text.escape("😀\ud800x\udc00")).isEqualTo("😀\\ud800x\\udc00");
        assertThat(Text.oneLine("  " + "a".repeat(400))).hasSize(301).endsWith("…");
        assertThat(Text.oneLine(null)).isEmpty();
    }
}
