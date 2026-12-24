package org.apiexplorer.json;

import org.apiexplorer.json.Difference.Kind;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class JsonDiffTest {

    @Test
    void doesNotCountTheOrderOfPropertiesOrTheFormOfNumbers() {
        assertThat(compare("{'a': 1, 'b': [1.0, null]}", "{'b': [1, null], 'a': 1.00}").kind()).isEqualTo(Kind.SAME);
    }

    @Test
    void findsWhatIsDifferentInAnObject() {
        final var difference = compare("{'a': 1, 'b': {'c': true}, 'd': 'x', 'n': null}", "{'a': '1', 'b': {'c': true}, 'e': {'f': 1, 'g': 2}}");

        assertThat(difference.children()).extracting(Difference::name, Difference::kind).containsExactly(
            tuple("a", Kind.CHANGED), tuple("b", Kind.SAME), tuple("d", Kind.ONLY_FIRST), tuple("n", Kind.ONLY_FIRST), tuple("e", Kind.ONLY_SECOND));
        assertThat(difference.count(Kind.ONLY_SECOND)).isEqualTo(1);
        assertThat(difference.children().getLast().children()).extracting(Difference::name).containsExactly("f", "g");
    }

    @Test
    void matchesItemsByTheirIdentifier() {
        final var difference = compare("[{'id': 1, 'v': 'a'}, {'id': 2, 'v': 'b'}, {'id': 3, 'v': 'c'}]",
            "[{'id': 9, 'v': 'z'}, {'id': 3, 'v': 'c'}, {'id': 1, 'v': 'A'}]");

        assertThat(difference.children()).extracting(Difference::name, Difference::kind).containsExactly(
            tuple("[id=1]", Kind.INSIDE), tuple("[id=2]", Kind.ONLY_FIRST), tuple("[id=3]", Kind.SAME), tuple("[id=9]", Kind.ONLY_SECOND));
        assertThat(difference.reordered()).isTrue();
        assertThat(difference.countReordered()).isEqualTo(1);
    }

    @Test
    void usesAnotherIdentifierWhenTheFirstHasNothingInCommon() {
        final var first = "[{'id': 1, 'code': 'x'}, {'id': 2, 'code': 'y'}]";
        final var second = "[{'id': 8, 'code': 'y'}, {'id': 7, 'code': 'x'}]";

        assertThat(compare(first, second).children()).extracting(Difference::name).containsExactly("[code=x]", "[code=y]");
        assertThat(compare(first, second, Set.of("ID"), ListMatching.AUTOMATIC).count(Kind.CHANGED)).isZero();
        assertThat(compare(first, second, Set.of(), ListMatching.POSITION).children()).extracting(Difference::name).containsExactly("[0]", "[1]");
        assertThat(compare(first, second, Set.of(), ListMatching.by("id")).count(Kind.ONLY_SECOND)).isEqualTo(2);
    }

    @Test
    void doesNotShiftTheItemsAfterANewOne() {
        final var difference = compare("['a', 'b', 'c', 'd']", "['new', 'a', 'b', 'x', 'd']");

        assertThat(difference.children()).extracting(Difference::kind)
            .containsExactly(Kind.ONLY_SECOND, Kind.SAME, Kind.SAME, Kind.CHANGED, Kind.SAME);
    }

    @Test
    void ignoresFieldsAtAnyDepth() {
        final var difference = compare("{'at': 1, 'in': [{'AT': 2, 'v': 1}]}", "{'at': 5, 'in': [{'AT': 6, 'v': 1}]}", Set.of("at"), ListMatching.AUTOMATIC);

        assertThat(difference.kind()).isEqualTo(Kind.SAME);
    }

    @Test
    void stopsWhenItIsCancelled() {
        final var list = Json.parse("[" + "{\"a\": [1, 2]}, ".repeat(100) + "3]").orElseThrow();
        for (final var ignored : List.of(Set.<String>of(), Set.of("b"))) {
            Thread.currentThread().interrupt();
            try {
                assertThatThrownBy(() -> JsonDiff.compare(list, Json.parse("[4]").orElseThrow(), ignored, ListMatching.AUTOMATIC))
                    .isInstanceOf(CancellationException.class);
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    void comparesDifferentTypes() {
        assertThat(compare("[]", "{}").kind()).isEqualTo(Kind.CHANGED);
        assertThat(compare("[]", "[1]").count(Kind.ONLY_SECOND)).isEqualTo(1);
        assertThat(compare("null", "0").kind()).isEqualTo(Kind.CHANGED);
        assertThat(JsonDiff.findIdentifiers(parse("[{'b': 1, 'o': {}}]"), parse("{'x': [{'a': 1}]}"))).containsExactly("a", "b");
    }

    private static Difference compare(String first, String second) {
        return compare(first, second, Set.of(), ListMatching.AUTOMATIC);
    }

    private static Difference compare(String first, String second, Set<String> ignored, ListMatching matching) {
        return JsonDiff.compare(parse(first), parse(second), ignored, matching);
    }

    private static JsonNode parse(String text) {
        return Json.parse(text.replace('\'', '"')).orElseThrow();
    }

    @Test
    void keepsOnlyTheRowsWhichAreWanted() {
        final var first = Json.parse("{\"a\": {\"x\": 1, \"y\": [{\"id\": 7}]}, \"b\": {\"x\": 1, \"y\": 2}}").orElseThrow();
        final var second = Json.parse("{\"a\": {\"x\": 1, \"y\": [{\"id\": 7}]}, \"b\": {\"x\": 1, \"y\": 3}}").orElseThrow();
        final var compared = JsonDiff.compare(first, second, Set.of(), ListMatching.AUTOMATIC);

        final var same = compared.children().getFirst();
        assertThat(same.kind()).isEqualTo(Difference.Kind.SAME);
        assertThat(same.children()).hasSize(2).extracting(Difference::name).containsExactly("x", "y");
        assertThat(same.children().getLast().children()).extracting(Difference::name).containsExactly("[id=7]");

        assertThat(compared.filter(false, "")).isSameAs(compared);
        final var different = compared.filter(true, "");
        assertThat(different.children()).extracting(Difference::name).containsExactly("b");
        assertThat(different.children().getFirst().children()).extracting(Difference::name).containsExactly("y");
        assertThat(compared.filter(false, "ID=7").children()).extracting(Difference::name).containsExactly("a");
        assertThat(compared.filter(true, "id=7").children()).isEmpty();
    }

}
