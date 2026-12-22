package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * Sorts the rows of a table by one of its columns.
 *
 * @param value the value of a row, or null when the row does not have it
 */
public record JsonOrder(Function<JsonLocation, JsonNode> value, boolean descending) {

    /**
     * Sorts by the first order, then by the next ones. The rows which are the same stay as they were.
     */
    public static List<JsonLocation> sort(List<JsonLocation> rows, List<JsonOrder> orders) {
        if (orders.isEmpty()) {
            return rows;
        }
        // Each value is looked for a single time, not at each comparison
        final var keyed = rows.stream().map(row -> new Keyed(row, orders.stream().map(order -> order.value.apply(row)).toArray(JsonNode[]::new)))
            .toArray(Keyed[]::new);
        Comparator<Keyed> comparator = (_, _) -> 0;
        for (int i = 0; i < orders.size(); i++) {
            final var index = i;
            final var next = Comparator.<Keyed, JsonNode>comparing(row -> row.keys[index], JsonColumns.VALUE_ORDER);
            comparator = comparator.thenComparing(orders.get(i).descending ? next.reversed() : next);
        }
        Arrays.parallelSort(keyed, comparator);
        return Arrays.stream(keyed).map(Keyed::row).toList();
    }

    private record Keyed(JsonLocation row, JsonNode[] keys) {
    }

}
