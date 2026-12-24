package org.apiexplorer.json;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JsonFilterTest {

    private static final String ORDERS = """
        [{"id": 1, "status": "FAILED", "total": 100.50, "created": "2026-12-01T10:00:00Z", "customer": {"city": "Cluj", "app.version": "1.10"},
          "lines": [{"sku": "a", "price": 5}, {"sku": "b", "price": 50}], "note": null, "first name": "Pop, Ann", "paid": true},
         {"id": 2, "status": "OK", "total": 99, "created": "2026-11-30T10:00:00Z", "customer": {"city": "Iasi", "app.version": "1.1"},
          "lines": [{"sku": "c", "price": 7}], "note": "", "first name": "Say \\"hi\\"", "paid": false},
         {"id": 3, "status": "failed", "total": "250.00", "created": "2026-12-24T10:00:00Z", "customer": {"city": "Cluj-Napoca"},
          "lines": [], "note": "call back", "first name": "=x"},
         {"id": 4, "total": "n/a"}]
        """;

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "status = FAILED | 1 3",
        "STATUS=failed | 1 3",
        "status == FAILED | 1 3",
        "status != FAILED | 2 4",
        "status = FAILED, total > 100 | 1 3",
        "status = FAILED, total > 100.5, | 3",
        "total >= 99 | 1 2 3",
        "total < 100 | 2",
        "total <= 100.5 | 1 2",
        "total = 99.0 | 2",
        "created > 2026-12-01 | 1 3",
        "created ~ 2026-12 | 1 3",
        "paid = true | 1",
        "customer.city = cluj | 1",
        "customer.city ~ cluj | 1 3",
        "customer.app.version = 1.1 | 2",
        "customer = iasi | 2",
        "lines.price > 6 | 1 2",
        "lines.sku = A | 1",
        "lines.sku != a | 2 3 4",
        "lines = \"\" | 3 4",
        "note = \"\" | 1 2 4",
        "note != \"\" | 3",
        "note = null | 1",
        "first name = \"Pop, Ann\", id = 1 | 1",
        "\"first name\" ~ hi | 2",
        "id > 1, id < 4 | 2 3"
    })
    void keepsTheRowsWhichMeetAllTheConditions(String text, String expected) {
        final var filter = JsonFilter.of(text, records(ORDERS, true));

        assertThat(filter.problem()).isEmpty();
        assertThat(ids(filter)).isEqualTo(expected);
        // Without the groups, the columns are not the same
        assertThat(ids(JsonFilter.of(text, records(ORDERS, false)))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "status = FAILED, tot | 1 3 | tot",
        "status = FAILED, totl > 100 | 1 3 | There is no column totl",
        "customer.town = Cluj, id = 1 | 1 | There is no column customer.town",
        "total >, id = 1 | 1 | A value is missing after total >",
        "status =, id = 1 | 1 | A value is missing after status =",
        "total > \"\" | 1 2 3 4 | A value is missing",
        "status = \"FAILED | 1 2 3 4 | must end with a quote",
        "= 5 | 1 2 3 4 | must look like"
    })
    void leavesOutAConditionWithAMistake(String text, String expected, String problem) {
        final var filter = JsonFilter.of(text, records(ORDERS, true));

        assertThat(filter.problem()).contains(problem);
        assertThat(ids(filter)).isEqualTo(expected);
    }

    @Test
    void findsAgainWhatItWrites() {
        final var records = records(ORDERS, true);
        for (final var row : records.rows()) {
            final var name = row.child("first name");
            if (name != null) {
                final var value = Json.preview(name.getNode());
                assertThat(JsonFilter.of(JsonFilter.write("first name", true, value), records).filterRows(records.rows())).containsExactly(row);
                assertThat(JsonFilter.of(JsonFilter.write("first name", false, value), records).filterRows(records.rows())).hasSize(3).doesNotContain(row);
            }
        }
        assertThat(JsonFilter.write("status", true, "FAILED")).isEqualTo("status = FAILED");
        assertThat(JsonFilter.write("a>b", false, "")).isEqualTo("\"a>b\" != \"\"");
        assertThat(JsonFilter.write("name", true, "a \"b\", c")).isEqualTo("name = \"a \"\"b\"\", c\"");
    }

    @Test
    void filtersTheRowsWhichAreNotObjects() {
        final var records = records("[1, 5, {\"value\": 7}, \"x\", {\"id\": 9}]", true);

        // A column with the same name comes first
        assertThat(JsonFilter.of("Value > 2", records).filterRows(records.rows())).extracting(JsonLocation::getIndex).containsExactly(2);

        final var numbers = records("[1, 5, 10]", true);
        assertThat(JsonFilter.of("Value > 2", numbers).filterRows(numbers.rows())).extracting(JsonLocation::getIndex).containsExactly(1, 2);
    }

    @Test
    void hidesNothingWithoutConditions() {
        final var records = records(ORDERS, true);

        assertThat(JsonFilter.of(" ", records)).isSameAs(JsonFilter.NONE);
        assertThat(JsonFilter.NONE.filterRows(records.rows())).isSameAs(records.rows());
        // An empty answer has no columns, which is not a mistake of the user
        assertThat(JsonFilter.of("status = FAILED", records("[]", true)).problem()).isEmpty();
    }

    private static String ids(JsonFilter filter) {
        return String.join(" ", filter.filterRows(records(ORDERS, true).rows()).stream().map(row -> row.child("id").getNode().asString()).toList());
    }

    private static JsonRecords records(String json, boolean grouped) {
        return JsonRecords.of(List.copyOf(JsonLocation.root(Json.parse(json).orElseThrow()).children()), grouped);
    }

}
