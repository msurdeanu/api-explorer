package org.apiexplorer.json;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.IntNode;

import java.util.LinkedHashMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class CompactMapTest {

    @Test
    void worksAsAnyOtherMapBeforeAndAfterItGrows() {
        for (final var size : new int[] {0, 1, 4, 5, 16, 17, 100}) {
            final var map = new CompactMap();
            final var expected = new LinkedHashMap<String, JsonNode>();
            for (int i = 0; i < size; i++) {
                assertThat(map.put("name" + i, IntNode.valueOf(i))).isNull();
                expected.put("name" + i, IntNode.valueOf(i));
            }

            assertThat(map).hasSize(size).isEqualTo(expected).hasSameHashCodeAs(expected);
            assertThat(map.keySet()).containsExactlyElementsOf(expected.keySet());
            assertThat(map.get("other")).isNull();
            assertThat(map.containsKey("other")).isFalse();
            if (size > 0) {
                assertThat(map.put("name0", IntNode.valueOf(-1))).isEqualTo(IntNode.valueOf(0));
                assertThat(map.get("name0")).isEqualTo(IntNode.valueOf(-1));
                assertThat(map).hasSize(size);
            }
        }
    }

    @Test
    void keepsTheAnswerAsItWasReceived() {
        final var many = IntStream.range(0, 40).mapToObj(i -> "\"p" + i + "\":" + i).collect(Collectors.joining(",", "{", "}"));
        final var text = "[{\"b\":\"x\",\"a\":{\"b\":\"x\",\"c\":null}},{},[]," + many + "]";

        final var json = Json.parse(text).orElseThrow();

        assertThat(json).hasToString(text);
        assertThat(json.at("/0/b")).isSameAs(json.at("/0/a/b"));
        assertThat(json).isEqualTo(Json.parse(text.getBytes()).orElseThrow());
        assertThat(Json.parse("{\"b\": 1, \"a\": 2}")).isEqualTo(Json.parse("{\"a\": 2, \"b\": 1}"));
        assertThat(Json.parse(" ".getBytes())).isEmpty();
        assertThat(Json.parse("<html>".getBytes())).isEmpty();
    }

}
