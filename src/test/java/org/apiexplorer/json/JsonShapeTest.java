package org.apiexplorer.json;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JsonShapeTest {

    private static final String CUSTOMERS = """
        [{"id": 1, "address": {"city": "Cluj", "geo": {"lat": 1}}, "orders": [{"total": 1}, {"total": 2}], "tags": []},
         {"id": 2, "address": {"city": "Iasi", "geo": null}, "orders": [{"total": 3}], "note": ""}]
        """;

    @Test
    void putsTogetherTheSamePartOfAllTheRecords() {
        final var shape = shape(CUSTOMERS);

        assertThat(shape.children()).extracting(JsonShape::name).containsExactly("address", "orders");
        final var orders = shape.children().getLast();
        assertThat(orders.size()).isEqualTo(3);
        assertThat(orders.isList()).isTrue();
        assertThat(orders.single()).isEmpty();
        assertThat(orders.records()).extracting(JsonLocation::path).containsExactly("$[0].orders[0]", "$[0].orders[1]", "$[1].orders[0]");
        assertThat(shape.children().getFirst().children()).extracting(JsonShape::name).containsExactly("geo");
    }

    @Test
    void findsThePartOfAPlace() {
        final var shape = shape(CUSTOMERS);
        final var customer = JsonLocation.root(Json.parse(CUSTOMERS).orElseThrow()).children().getFirst();

        assertThat(shape.find(customer)).isSameAs(shape);
        assertThat(shape.find(customer.child("orders")).name()).isEqualTo("orders");
        assertThat(shape.find(customer.child("address").child("geo")).trail()).extracting(JsonShape::name).containsExactly("", "address", "geo");
        assertThat(shape.find(customer.child("tags"))).isSameAs(shape);
    }

    @Test
    void startsFromTheListInsideTheUsualWrappers() {
        assertThat(shape("{\"page\": 0, \"content\": [{\"id\": 1}]}").findMain().name()).isEqualTo("content");
        assertThat(shape("{\"data\": {\"total\": 1, \"items\": [{\"id\": 1}]}}").findMain().name()).isEqualTo("items");
        assertThat(shape("{\"_embedded\": {\"customers\": [{\"id\": 1}]}, \"_links\": {\"self\": {}}}").findMain().name()).isEqualTo("customers");
        assertThat(shape("{\"id\": 1, \"orders\": [{\"id\": 1}]}").findMain().name()).isEmpty();
        assertThat(shape("{\"data\": {\"id\": 1}}").findMain().name()).isEmpty();
        assertThat(shape("5").findMain().children()).isEmpty();
    }

    @Test
    void readsListsOfLists() {
        final var shape = shape("[[{\"a\": {\"b\": 1}}], [{\"a\": {\"b\": 2}}]]");

        assertThat(shape.children()).extracting(JsonShape::name).containsExactly("[ ]");
        assertThat(shape.children().getFirst().children()).extracting(JsonShape::name).containsExactly("a");
    }

    @Test
    void groupsTheColumnsOfAnObject() {
        final var records = List.copyOf(Json.parse(CUSTOMERS).orElseThrow().values());

        final var columns = JsonColumn.of(records.stream(), true);

        assertThat(columns).extracting(JsonColumn::name).containsExactly("id", "address", "orders", "tags", "note");
        assertThat(columns.get(1).children()).extracting(JsonColumn::name).containsExactly("city", "geo");
        assertThat(columns).extracting(JsonColumn::empty).containsExactly(false, false, false, true, true);
        assertThat(JsonColumn.of(records.stream(), false)).allMatch(column -> column.children().isEmpty());
    }

    private static JsonShape shape(String json) {
        return JsonShape.root(JsonLocation.root(Json.parse(json).orElseThrow()));
    }

}
