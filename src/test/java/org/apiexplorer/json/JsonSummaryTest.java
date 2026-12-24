package org.apiexplorer.json;

import org.apiexplorer.json.JsonSummary.Frequent;
import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class JsonSummaryTest {

    @Test
    void countsTheValues() {
        final var summary = summarize("[{\"v\": \"OK\"}, {\"v\": \"FAILED\"}, {\"v\": \"FAILED\"}, {\"v\": \"\"}, {\"v\": null}, {}, {\"v\": \"NEW\"}]");

        assertThat(summary.rows()).isEqualTo(7);
        assertThat(summary.empty()).isEqualTo(3);
        assertThat(summary.distinct()).isEqualTo(3);
        assertThat(summary.frequent()).containsExactly(new Frequent("FAILED", 2), new Frequent("OK", 1), new Frequent("NEW", 1));
        assertThat(summary.minimum()).isEqualTo("FAILED");
        assertThat(summary.maximum()).isEqualTo("OK");
    }

    @Test
    void findsTheSmallestAndTheLargestNumber() {
        final var numbers = summarize("[{\"v\": 99}, {\"v\": 100.50}, {\"v\": \"250.00\"}, {\"v\": -3}, {\"v\": \"n/a\"}, {\"v\": \"n/a\"}]");
        assertThat(numbers.minimum()).isEqualTo("-3");
        assertThat(numbers.maximum()).isEqualTo("250.00");
        assertThat(numbers.notNumbers()).isEqualTo(2);

        final var texts = summarize("[{\"v\": \"9\"}, {\"v\": \"10\"}]");
        assertThat(texts.minimum()).isEqualTo("9");
        assertThat(texts.maximum()).isEqualTo("10");

        // A name which looks like a number does not change the order of the others
        final var names = summarize("[{\"v\": \"Zoe\"}, {\"v\": \"112\"}, {\"v\": \"ann\"}]");
        assertThat(names.minimum()).isEqualTo("112");
        assertThat(names.maximum()).isEqualTo("Zoe");
        assertThat(names.notNumbers()).isZero();
    }

    @Test
    void findsTheFirstAndTheLastDate() {
        final var dates = summarize("[{\"v\": \"2026-12-24T10:00:00Z\"}, {\"v\": \"2026-02-01T10:00:00Z\"}]");

        assertThat(dates.minimum()).startsWith("2026-02");
        assertThat(dates.maximum()).startsWith("2026-12");
        assertThat(summarize("[{\"v\": true}, {\"v\": false}]").minimum()).isEmpty();
    }

    @Test
    void countsTheRowsWhichAFilterWouldKeep() {
        final var json = "[{\"v\": [\"vip\", \"new\", \"vip\"]}, {\"v\": [\"vip\"]}, {\"v\": []}, {\"v\": [null]}, {\"v\": \"new\"}]";
        final var records = JsonRecords.of(JsonLocation.root(Json.parse(json).orElseThrow()).children(), true);

        final var summary = summarize(json);

        assertThat(summary.frequent()).containsExactly(new Frequent("vip", 2), new Frequent("new", 2));
        assertThat(summary.empty()).isEqualTo(2);
        assertThat(JsonFilter.of("v = \"\"", records).filterRows(records.rows())).hasSize(summary.empty());
        summary.frequent().forEach(value ->
            assertThat(JsonFilter.of(JsonFilter.write("v", true, value.value()), records).filterRows(records.rows())).hasSize(value.rows()));
    }

    @Test
    void doesNotLookInsideTheObjects() {
        final var summary = summarize("[{\"v\": {\"a\": 1}}, {\"v\": {}}, {\"v\": [{\"a\": 1}]}]");

        assertThat(summary.objects()).isTrue();
        assertThat(summary.empty()).isEqualTo(1);
        assertThat(summary.distinct()).isZero();
        assertThat(summary.minimum()).isEmpty();
    }

    @Test
    void keepsOnlyTheMostFrequentValues() {
        final var json = IntStream.range(0, 200).mapToObj(index -> "{\"v\": " + index % 120 + "}").collect(Collectors.joining(",", "[", "]"));

        final var summary = summarize(json);

        assertThat(summary.distinct()).isEqualTo(120);
        assertThat(summary.frequent()).hasSize(JsonSummary.MAX_FREQUENT).allMatch(value -> value.rows() == 2);
        assertThat(summary.maximum()).isEqualTo("119");
    }

    private static JsonSummary summarize(String json) {
        return JsonSummary.of(JsonLocation.root(Json.parse(json).orElseThrow()).children(), row -> row.getNode().get("v"));
    }

}
