package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * How a list becomes a table.
 */
public final class JsonColumns {

    /** Numbers by their size, before the texts, and what is missing at the end. */
    public static final Comparator<JsonNode> VALUE_ORDER = Comparator.nullsLast(JsonColumns::compare);

    private JsonColumns() {
    }

    /**
     * The names of the properties of all the objects, in the order they are met.
     */
    public static List<String> of(List<JsonNode> items) {
        final var names = new LinkedHashSet<String>();
        items.forEach(item -> names.addAll(item.propertyNames()));
        return List.copyOf(names);
    }

    private static int compare(JsonNode first, JsonNode second) {
        if (first.isNumber() && second.isNumber()) {
            return first.decimalValue().compareTo(second.decimalValue());
        }
        final var order = Integer.compare(rank(first), rank(second));
        if (order != 0) {
            return order;
        }
        return first.isContainer() ? Integer.compare(first.size(), second.size())
            : String.CASE_INSENSITIVE_ORDER.compare(first.asString(""), second.asString(""));
    }

    private static int rank(JsonNode node) {
        if (node.isNull()) {
            return 3;
        }
        return node.isNumber() ? 0 : node.isContainer() ? 2 : 1;
    }

}
