package org.apiexplorer.json;

import org.apiexplorer.domain.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsonPathTest {

    private static final String SHOP = """
        {"limit": 100, "items": [
          {"id": 1, "status": "FAILED", "total": 120.50, "customer": {"city": "Cluj", "first-name": "Ann"}, "tags": ["vip", "new"], "note": null},
          {"id": 2, "status": "OK", "total": 80, "customer": {"city": "Iasi"}, "tags": []},
          {"id": 3, "status": "FAILED", "total": 100.0, "customer": {"city": "Cluj-Napoca"}, "error": {"id": 9, "it's": 1}}],
         "a.b": {"\\"q\\"": true}}
        """;

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '`', value = {
        "$ ; $",
        "$.limit ; $.limit",
        "limit ; $.limit",
        "items[0].id ; $.items[0].id",
        "$.items[*].id ; $.items[0].id $.items[1].id $.items[2].id",
        "$['items'][-1][\"id\"] ; $.items[2].id",
        "$.items[0, 2].total ; $.items[0].total $.items[2].total",
        "$.items[0]['id', 'total'] ; $.items[0].id $.items[0].total",
        "$.items[1:].id ; $.items[1].id $.items[2].id",
        "$.items[:-1].id ; $.items[0].id $.items[1].id",
        "$.items[::2].id ; $.items[0].id $.items[2].id",
        "$.items[::-1].id ; $.items[2].id $.items[1].id $.items[0].id",
        "$.items[5:1:-1].id ; $.items[2].id",
        "$.items[0:3:0].id ; ``",
        "$..id ; $.items[0].id $.items[1].id $.items[2].id $.items[2].error.id",
        "$.items[2]..* ; $.items[2].id $.items[2].status $.items[2].total $.items[2].customer $.items[2].error "
            + "$.items[2].customer.city $.items[2].error.id $.items[2].error['it\\'s']",
        "$..[0] ; $.items[0] $.items[0].tags[0]",
        "$.items[0].customer.first-name ; $.items[0].customer['first-name']",
        "$.missing.id ; ``",
        "$.items[7] ; ``",
        "$.limit[0] ; ``"
    })
    void findsThePlaces(String expression, String expected) {
        assertThat(paths(expression)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '`', value = {
        "?@.status == 'FAILED' ; 1 3",
        "?(@.status=='FAILED' && @.total > 100) ; 1",
        "?@.status = \"OK\" ; 2",
        "?@.status != 'FAILED' ; 2",
        "?@.total >= 100 ; 1 3",
        "?@.total == 100 ; 3",
        "?100 < @.total ; 1",
        "?@.total > $.limit ; 1",
        "?@.error ; 3",
        "?!@.error ; 1 2",
        "?@.note ; 1",
        "?@.note == null ; 1",
        "?@.id == 1 || @.id == 2 && @.total < 10 ; 1",
        "?(@.id == 1 || @.id == 2) && !(@.status == 'OK') ; 1",
        "?@.tags[*] == 'vip' ; 1",
        "?@.tags[?@ == 'new'] ; 1",
        "?length(@.tags) == 0 ; 2",
        "?length(@.status) > 2 ; 1 3",
        "?count(@.customer.*) == 2 ; 1",
        "?value(@..city) == 'Iasi' ; 2",
        "?search(@.customer.city, '^Cluj') ; 1 3",
        "?match(@.customer.city, '(?i)cluj') ; 1",
        "?@.missing == @.other ; 1 2 3",
        "?@.status > 5 ; ``",
        "?@.status >= 'G' ; 2"
    })
    void filters(String filter, String expected) {
        final var found = JsonPath.parse("$.items[" + filter + "].id").find(root());

        assertThat(found.stream().map(place -> place.getNode().asString()).collect(Collectors.joining(" "))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '`', value = {
        "`` ; an expression",
        "$.items[ ; an index",
        "$.items[0 ; Expected ] at the end",
        "$.items.. ; a name or *",
        "$items ; a dot or a bracket before items",
        "$.items[?@.id == ] ; Expected a value such as @.id, 5 or 'text' before ]",
        "$.items[?@.id == 'a] ; a quote at the end",
        "$.items[?5] ; a comparison",
        "$.items[?(@.id == 1] ; Expected )",
        "$.items[?match(@.id, '(')] ; a good pattern",
        "$.items[?sum(@.id) == 1] ; length()",
        "$.items[?match(@.id, '\\d+')] ; Expected \\\\ for a backslash before d+')]",
        "$.items[99999999999] ; Expected ]"
    })
    void tellsWhereTheMistakeIs(String expression, String message) {
        assertThatThrownBy(() -> JsonPath.parse(expression)).isInstanceOf(ApiException.class).hasMessageContaining(message);
    }

    @Test
    void takesABackslashWhichIsWrittenTwice() {
        final var root = JsonLocation.root(Json.parse("[{\"a\": \"12\"}, {\"a\": \"d\"}, {\"a\": \"it's \\\"x\\\" \\\\ /\"}]").orElseThrow());

        assertThat(JsonPath.parse("$[?match(@.a, '\\\\d+')]").find(root)).extracting(JsonLocation::path).containsExactly("$[0]");
        assertThat(JsonPath.parse("$[?@.a == 'it\\'s \\\"x\\\" \\\\ \\/']").find(root)).extracting(JsonLocation::path).containsExactly("$[2]");
    }

    @Test
    void doesNotGoTooDeep() {
        assertThatThrownBy(() -> JsonPath.parse("$[?" + "(".repeat(50_000))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> JsonPath.parse("$[?" + "!".repeat(50_000))).isInstanceOf(ApiException.class);
    }

    @Test
    void findsAgainThePathOfEachValue() {
        final var all = JsonPath.parse("$..*").find(root());

        assertThat(all).hasSizeGreaterThan(25)
            .allSatisfy(place -> assertThat(JsonPath.parse(place.path()).find(root())).singleElement().extracting(JsonLocation::path).isEqualTo(place.path()));
    }

    @Test
    void findsTheSameInABigAnswer() {
        final var items = String.join(",", Collections.nCopies(2_000, "{\"id\": 1, \"lines\": [{\"sku\": \"a\"}, {\"sku\": \"b\", \"n\": {\"x\": 7}}]}"));
        final var root = JsonLocation.root(Json.parseIndexed(("{\"items\": [" + items + "]}").getBytes(StandardCharsets.UTF_8)).orElseThrow());

        final var found = JsonPath.parse("$.items[1998:].lines[?@.sku == 'b'].n.x").find(root);

        assertThat(found).extracting(JsonLocation::path).containsExactly("$.items[1998].lines[1].n.x", "$.items[1999].lines[1].n.x");
        assertThat(found).extracting(place -> place.getNode().asInt()).containsExactly(7, 7);
        assertThat(JsonPath.parse("$..x").find(root)).hasSize(2_000);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '`', value = {"$ ; true", "$.items[0]['customer'].city ; true", "$.items[*] ; false", "$..id ; false",
        "$.items[0:1] ; false", "$['limit', 'items'] ; false"})
    void knowsWhetherItLeadsToASinglePlace(String expression, boolean single) {
        assertThat(JsonPath.parse(expression).isSingle()).isEqualTo(single);
    }

    @Test
    void findsTheRecordsOfEachPart() {
        final var root = JsonLocation.root(Json.parse("{\"the items\": [{\"lines\": [{\"a\": [[1, 2], [3]]}]}, {\"lines\": [{\"a\": [[4]]}, {\"b\": {\"c\": 1}}]}]}").orElseThrow());
        var shape = JsonShape.root(root);
        while (!shape.children().isEmpty()) {
            shape = shape.children().getFirst();
            assertThat(JsonPath.parse(shape.path()).find(root)).extracting(JsonLocation::path)
                .isNotEmpty().containsExactlyElementsOf(shape.records().stream().map(JsonLocation::path).toList());
        }
        assertThat(shape.path()).isEqualTo("$['the items'][*].lines[*].a[*][*]");
    }

    private static String paths(String expression) {
        final List<JsonLocation> found = JsonPath.parse(expression).find(root());
        return found.stream().map(JsonLocation::path).collect(Collectors.joining(" "));
    }

    private static JsonLocation root() {
        return JsonLocation.root(Json.parse(SHOP).orElseThrow());
    }

}
