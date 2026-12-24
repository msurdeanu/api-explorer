package org.apiexplorer.json;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A big answer must look the same as when it is read whole.
 */
class IndexedReaderTest {

    private static final String LIST = IntStream.range(0, 1200).mapToObj(i -> switch (i % 6) {
        case 0 -> "{\"id\": " + i + ", \"city\": \"Brașov ]}, \\\" " + i + "\", \"tags\": [\"a\", \"b\"], \"owner\": {\"name\": \"n" + i + "\", \"geo\": {\"lat\": 1.50}}}";
        case 1 -> " -" + i + ".50 ";
        case 2 -> "\"ț" + i + "\"";
        case 3 -> "null";
        case 4 -> "[" + i + ", [" + i + "]]\n";
        default -> "{ }";
    }).collect(Collectors.joining(",", "[", "]"));

    @ParameterizedTest
    @ValueSource(strings = {"%s", "  %s\n ", "\uFEFF%s", "{\"page\": 1, \"content\": %s, \"last\": true}", "{\"a\": [{\"items\": %s}, {\"items\": [1]}], \"b\": %1$s}"})
    void readsTheSameValues(String template) {
        final var text = bytes(template.formatted(LIST));
        final var expected = Json.parse(text).orElseThrow();

        final var json = Json.parseIndexed(text).orElseThrow();

        assertThat(json).isEqualTo(expected).hasToString(expected.toString());
        assertThat(Json.pretty(json)).isEqualTo(Json.pretty(expected));
        assertThat(describe(JsonLocation.root(json))).isEqualTo(describe(JsonLocation.root(expected)));
    }

    @Test
    void doesNotKeepTheItemsOfALongList() {
        final var json = Json.parseIndexed(bytes(LIST)).orElseThrow();

        assertThat(json).isInstanceOf(IndexedArray.class).hasSize(1200);
        final var item = json.get(6);
        assertThat(item.get("id").asInt()).isEqualTo(6);
        IntStream.range(300, 900).forEach(json::get);
        assertThat(json.get(6)).isEqualTo(item).isNotSameAs(item);
        assertThat(Json.parseIndexed(bytes("[1, 2]")).orElseThrow()).isNotInstanceOf(IndexedArray.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {",", " ,", ",\n  ", " , "})
    void readsSimpleValuesNextToEachOther(String separator) {
        final var values = List.of("7", "-1.50", "true", "null", "\",]\"", "[1,[2]]", "{\"a\":[3]}");
        for (final var last : values) {
            final var items = IntStream.range(0, 1000).mapToObj(i -> values.get(i % values.size())).collect(Collectors.joining(separator, "[", separator + last + "]"));
            final var text = bytes(items);

            final var json = Json.parseIndexed(text).orElseThrow();

            assertThat(json).isInstanceOf(IndexedArray.class);
            assertThat(IntStream.range(0, json.size()).mapToObj(json::get).toList()).isEqualTo(List.copyOf(Json.parse(text).orElseThrow().values()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "<html>", "[1, 2", "[1] x", "{\"a\": }"})
    void refusesWhatIsNotJson(String text) {
        assertThat(Json.parseIndexed(bytes(text))).isEmpty();
    }

    @Test
    void refusesAMistakeInALongList() {
        assertThat(Json.parseIndexed(bytes(LIST.replace("\"n900\"", "n900")))).isEmpty();
        assertThat(Json.parseIndexed(bytes(LIST.replace("\"n900\"", "\"n\\q\"")))).isEmpty();
    }

    @Test
    void findsTheSameModelAndRows() {
        final var records = IntStream.range(0, 1000).mapToObj(i -> "{\"id\": " + i + ", \"note\": \"\", \"address\": {\"city\": \"c" + i % 7 + "\"}, \"orders\": ["
            + (i % 3 == 0 ? "{\"total\": " + i + ", \"lines\": [{\"sku\": \"s" + i + "\"}]}" : "") + "]" + (i == 700 ? ", \"rare\": {\"x\": 1}" : "") + "}")
            .collect(Collectors.joining(",", "{\"total\": 1000, \"content\": [", "]}"));
        final var expected = Json.parse(bytes(records)).orElseThrow();
        final var json = Json.parseIndexed(bytes(records)).orElseThrow();

        final var shape = JsonShape.root(JsonLocation.root(json)).findMain();
        final var expectedShape = JsonShape.root(JsonLocation.root(expected)).findMain();
        assertThat(describe(shape)).isEqualTo(describe(expectedShape)).contains("orders 334", "lines 334", "rare 1");
        final var rare = shape.children().stream().filter(child -> "rare".equals(child.name())).findFirst().orElseThrow();
        assertThat(rare.single().orElseThrow().path()).isEqualTo("$.content[700].rare");
        assertThat(JsonRecords.of(shape.records(), true).columns()).isEqualTo(JsonRecords.of(expectedShape.records(), true).columns());

        for (final var text : List.of("s99", "C3", "sku", "total", "nothing")) {
            final var search = JsonSearch.of(json, text);
            final var expectedSearch = JsonSearch.of(expected, text);
            assertThat(search.count()).as(text).isEqualTo(expectedSearch.count());
            assertThat(paths(search.filterRows(shape.records()))).as(text).isEqualTo(paths(expectedSearch.filterRows(expectedShape.records())));
            final var orders = shape.children().stream().filter(child -> "orders".equals(child.name())).findFirst().orElseThrow();
            final var expectedOrders = expectedShape.children().stream().filter(child -> "orders".equals(child.name())).findFirst().orElseThrow();
            assertThat(paths(search.filterRows(orders.records()))).as(text).isEqualTo(paths(expectedSearch.filterRows(expectedOrders.records())));
        }
    }

    private static List<String> paths(List<JsonLocation> places) {
        return places.stream().map(JsonLocation::path).toList();
    }

    private static List<String> describe(JsonLocation place) {
        final var described = new ArrayList<>(List.of(place.path() + " " + place.getNode()));
        place.children().forEach(child -> described.addAll(describe(child)));
        return described;
    }

    private static List<String> describe(JsonShape shape) {
        final var described = new ArrayList<>(List.of(shape.name() + " " + shape.size()));
        described.addAll(paths(shape.records()));
        shape.children().forEach(child -> described.addAll(describe(child)));
        return described;
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

}
