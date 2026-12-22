package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * A column of a table of records. A small object which all the records have becomes a group of columns.
 *
 * @param children the columns of the group, or none for a column with values
 * @param empty    whether no record has a value in it
 */
public record JsonColumn(String name, List<JsonColumn> children, boolean empty) {

    private static final int MAX_DEPTH = 2;
    private static final int MAX_GROUP = 12;
    private static final int MAX_COLUMNS = 60;

    /**
     * The columns for the records, in the order their properties are met. Each record is read once and not kept.
     *
     * @param grouped whether to open the objects inside the records, when there is room for them
     */
    public static List<JsonColumn> of(Stream<JsonNode> records, boolean grouped) {
        final var values = new Values();
        records.forEach(item -> values.addProperties(item, 1, grouped));
        final var columns = values.createColumns(true);
        return columns.stream().mapToInt(JsonColumn::countValues).sum() > MAX_COLUMNS ? values.createColumns(false) : columns;
    }

    public int countValues() {
        return children.isEmpty() ? 1 : children.stream().mapToInt(JsonColumn::countValues).sum();
    }

    /**
     * What is known about all the values of a property.
     */
    private static final class Values {

        private final Map<String, Values> properties = new LinkedHashMap<>();
        private boolean onlyObjects = true;
        private boolean empty = true;

        private void addProperties(JsonNode object, int depth, boolean grouped) {
            for (final var property : object.properties()) {
                if (depth == 1 || properties.size() <= MAX_GROUP || properties.containsKey(property.getKey())) {
                    properties.computeIfAbsent(property.getKey(), _ -> new Values()).add(property.getValue(), depth, grouped);
                }
            }
        }

        private void add(JsonNode value, int depth, boolean grouped) {
            if (value.isNull()) {
                return;
            }
            onlyObjects &= value.isObject();
            empty &= value.isContainer() ? value.isEmpty() : value.isString() && value.asString().isEmpty();
            if (grouped && onlyObjects && depth < MAX_DEPTH) {
                addProperties(value, depth + 1, true);
            }
        }

        private List<JsonColumn> createColumns(boolean grouped) {
            return properties.entrySet().stream().map(entry -> {
                final var values = entry.getValue();
                final var group = grouped && values.onlyObjects && values.properties.size() <= MAX_GROUP;
                return new JsonColumn(entry.getKey(), group ? values.createColumns(true) : List.of(), values.empty);
            }).toList();
        }

    }

}
