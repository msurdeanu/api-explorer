package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

/**
 * What the values of a column have in common. The items of a list count one by one, but only once for each row, as in a
 * {@link JsonFilter}. Unlike there, capital and small letters are not the same, because that may be what is wrong.
 *
 * @param rows       how many rows there are
 * @param empty      how many of them have no value: it is missing, null, an empty text or an empty list
 * @param distinct   how many different values there are
 * @param frequent   the values which are in the most rows, the first ones of them
 * @param minimum    the smallest number, or the first text, such as the oldest date. Empty when there is none
 * @param notNumbers in how many rows there is something else among the numbers, which does not count for the smallest and the
 *                   largest one
 * @param objects    whether there are objects, whose values are not looked at
 */
public record JsonSummary(int rows, int empty, int distinct, List<Frequent> frequent, String minimum, String maximum, int notNumbers, boolean objects) {

    public static final int MAX_FREQUENT = 50;

    /**
     * Reads the whole column, which takes long for a big answer.
     *
     * @param value the value of a row, or null when the row does not have it
     */
    public static JsonSummary of(List<JsonLocation> rows, Function<JsonLocation, JsonNode> value) {
        final var values = new Values();
        rows.forEach(row -> values.addRow(value.apply(row)));
        final var frequent = values.found.entrySet().stream()
            .sorted(Map.Entry.comparingByValue(Comparator.comparingInt((Count count) -> count.rows).reversed())).limit(MAX_FREQUENT)
            .map(entry -> new Frequent(entry.getKey(), entry.getValue().rows)).toList();
        final var ends = Ends.of(values.found);
        return new JsonSummary(rows.size(), values.empty, values.found.size(), frequent, ends.minimum, ends.maximum, ends.notNumbers, values.objects);
    }

    /**
     * A value, and in how many rows it is.
     */
    public record Frequent(String value, int rows) {
    }

    private static final class Values {

        /** In the order they are met, so that those which are as frequent stay in it. */
        private final Map<String, Count> found = new LinkedHashMap<>();
        private int empty;
        private boolean objects;

        private void addRow(JsonNode value) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException();
            }
            if (value == null || JsonFilter.isEmpty(value)) {
                empty++;
            } else if (value.isArray()) {
                final var inRow = new HashSet<String>();
                value.values().stream().filter(item -> !JsonFilter.isEmpty(item)).forEach(item -> {
                    if (item.isContainer() || inRow.add(Json.preview(item))) {
                        add(item);
                    }
                });
            } else {
                add(value);
            }
        }

        private void add(JsonNode value) {
            if (value.isContainer()) {
                objects = true;
                return;
            }
            final var count = found.computeIfAbsent(Json.preview(value), _ -> new Count());
            count.rows++;
            count.number |= value.isNumber();
            count.logical |= value.isBoolean();
        }

    }

    private static final class Count {

        private int rows;
        private boolean number;
        private boolean logical;

    }

    /**
     * The smallest and the largest value.
     */
    private record Ends(String minimum, String maximum, int notNumbers) {

        private static Ends of(Map<String, Count> found) {
            final var numbers = new LinkedHashMap<String, BigDecimal>();
            found.keySet().forEach(text -> {
                final var number = JsonFilter.readNumber(text);
                if (number != null) {
                    numbers.put(text, number);
                }
            });
            // An amount is often sent as a text, but a few names which look like numbers do not make a column of numbers
            if (!numbers.isEmpty() && (numbers.size() == found.size() || found.values().stream().anyMatch(count -> count.number))) {
                final var others = found.entrySet().stream().filter(entry -> !numbers.containsKey(entry.getKey()))
                    .mapToInt(entry -> entry.getValue().rows).sum();
                return of(numbers.keySet(), Comparator.comparing(numbers::get), others);
            }
            // There is nothing between true and false
            return of(found.values().stream().anyMatch(count -> count.logical) ? List.of() : found.keySet(), String.CASE_INSENSITIVE_ORDER, 0);
        }

        private static Ends of(Collection<String> texts, Comparator<String> order, int notNumbers) {
            return new Ends(texts.stream().min(order).orElse(""), texts.stream().max(order).orElse(""), notNumbers);
        }

    }

}
