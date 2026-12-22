package org.apiexplorer.json;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class JsonTest {

    private static final JsonNode PETS = Json.parse("""
        [
          {"id": 10, "name": "Rex", "owner": {"city": "Cluj", "phones": ["0740", "0741"]}},
          {"id": 9, "name": "Tom", "tags": [], "owner": null},
          {"id": 2.5, "name": "ana", "first name": "x"}
        ]
        """).orElseThrow();

    @Test
    void findsColumnsOfAllTheItems() {
        assertThat(JsonColumns.of(List.copyOf(PETS.values()))).containsExactly("id", "name", "owner", "tags", "first name");
    }

    @Test
    void sortsNumbersByTheirSizeAndWhatIsMissingAtTheEnd() {
        final var rows = List.copyOf(PETS.values());

        assertThat(rows.stream().map(row -> row.get("id")).sorted(JsonColumns.VALUE_ORDER).map(id -> id.asString()))
            .containsExactly("2.5", "9", "10");
        assertThat(rows.stream().map(row -> row.get("name")).sorted(JsonColumns.VALUE_ORDER).map(name -> name.asString()))
            .containsExactly("ana", "Rex", "Tom");
        assertThat(Stream.concat(Stream.of((JsonNode) null), rows.stream().map(row -> row.get("id"))).sorted(JsonColumns.VALUE_ORDER))
            .last().isNull();
    }

    @Test
    void tellsWhereAValueIs() {
        final var rows = JsonLocation.root(PETS).children();

        assertThat(rows.get(0).child("owner").child("phones").children().get(1).path()).isEqualTo("$[0].owner.phones[1]");
        assertThat(rows.get(2).child("first name").path()).isEqualTo("$[2]['first name']");
    }

    @Test
    void searchesAtAnyDepth() {
        final var rows = JsonLocation.root(PETS).children();
        final var search = JsonSearch.of(PETS, " 074 ");

        assertThat(search.count()).isEqualTo(2);
        assertThat(search.filterRows(rows)).containsExactly(rows.get(0));
        assertThat(search.matchesIn(rows.get(0).child("owner").getNode())).isTrue();
        assertThat(JsonSearch.of(PETS, "CITY").filterRows(rows)).containsExactly(rows.get(0));
        assertThat(JsonSearch.of(PETS, "name").filterRows(rows)).hasSize(3);
        assertThat(JsonSearch.of(PETS, "nothing").filterRows(rows)).isEmpty();
        assertThat(JsonSearch.of(PETS, "").filterRows(rows)).hasSize(3);
    }

    @Test
    void showsTheBeginningOfAModel() {
        assertThat(Json.preview(PETS)).isEqualTo("3 items");
        assertThat(Json.preview(PETS.get(0))).isEqualTo("id: 10, name: Rex, owner: {…}");
        assertThat(Json.preview(PETS.at("/0/owner/phones"))).isEqualTo("2 items: 0740, 0741");
        assertThat(Json.preview(PETS.at("/1/tags"))).isEqualTo("no items");
    }

    @Test
    void readsOnlyWholeJson() {
        assertThat(Json.parse("{\"a\": 1} x")).isEmpty();
        assertThat(Json.parse("<html>")).isEmpty();
        assertThat(Json.findError("{\"a\": 1}")).isEmpty();
        assertThat(Json.findError("{\n\"a\": }")).hasValueSatisfying(error -> assertThat(error).startsWith("Line 2: "));
    }

    @Test
    void sortsTheRowsByTheirValues() {
        final var rows = JsonLocation.root(Json.parse("[{\"n\": 10}, {\"n\": 9.5}, {}, {\"n\": \"a\"}, {\"n\": null}, {\"n\": 10, \"x\": 1}]").orElseThrow()).children();
        final Function<JsonLocation, JsonNode> number = row -> row.getNode().get("n");
        final Function<JsonLocation, JsonNode> other = row -> row.getNode().get("x");

        assertThat(JsonOrder.sort(rows, List.of())).isSameAs(rows);
        assertThat(JsonOrder.sort(rows, List.of(new JsonOrder(number, false)))).extracting(JsonLocation::getIndex).containsExactly(1, 0, 5, 3, 4, 2);
        assertThat(JsonOrder.sort(rows, List.of(new JsonOrder(number, true)))).extracting(JsonLocation::getIndex).containsExactly(2, 4, 3, 0, 5, 1);
        assertThat(JsonOrder.sort(rows, List.of(new JsonOrder(number, false), new JsonOrder(other, false)))).extracting(JsonLocation::getIndex)
            .containsExactly(1, 5, 0, 3, 4, 2);
    }

}
