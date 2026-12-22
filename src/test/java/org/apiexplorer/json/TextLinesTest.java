package org.apiexplorer.json;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextLinesTest {

    @Test
    void splitsATextInLines() {
        assertThat(TextLines.of("one\r\ntwo\n\nțâță")).containsExactly("one", "two", "", "țâță");
        assertThat(TextLines.of("a\n")).containsExactly("a");
        assertThat(TextLines.of("")).containsExactly("");
        assertThat(TextLines.of("one\ntwo\nthree").text(0, 1).lines()).containsExactly("one", "two");
    }

    @Test
    void cutsALongLineBetweenLetters() {
        final var text = "a" + "ș".repeat(3000) + "END\nnext";

        final var lines = TextLines.of(text);

        assertThat(lines).hasSizeGreaterThan(3).last().isEqualTo("next");
        assertThat(String.join("", lines.subList(0, lines.size() - 1))).isEqualTo("a" + "ș".repeat(3000) + "END");
        assertThat(lines.text(0, lines.size() - 1)).isEqualTo(text);
    }

    @Test
    void findsTheLineOfEachMatch() {
        final var lines = TextLines.of("Brașov, BRAȘOV\nCluj\nbrașov\n" + "x".repeat(1998) + "Needle");

        assertThat(lines.search("brașov")).containsExactly(0, 0, 2);
        assertThat(lines.search("needle")).as("a match where a long line is cut").containsExactly(3);
        assertThat(lines.search("nothing")).isEmpty();
        assertThat(lines.search("")).isEmpty();
    }

    @Test
    void writesJsonOnManyLines() {
        final var json = Json.parse("{\"a\": [1, {\"b\": \"ț\"}]}").orElseThrow();

        assertThat(String.join("\n", TextLines.of(json, 1))).isEqualTo(Json.pretty(json).replace("\r", ""));
    }

}
