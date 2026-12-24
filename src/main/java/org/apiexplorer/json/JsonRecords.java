package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The records of a part of an answer, ready to be shown in a table.
 *
 * @param mixed whether some of the rows are not objects, so they need a column of their own
 */
public record JsonRecords(List<JsonLocation> rows, List<JsonColumn> columns, boolean mixed) {

    /** The name of the column of their own. */
    public static final String VALUE_COLUMN = "Value";

    public static final JsonRecords NONE = new JsonRecords(List.of(), List.of(), false);

    public static JsonRecords of(List<JsonLocation> rows, boolean grouped) {
        final var objects = new AtomicInteger();
        final var records = rows.stream().map(JsonLocation::getNode).filter(JsonNode::isObject).peek(_ -> {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException();
            }
            objects.incrementAndGet();
        });
        final var columns = JsonColumn.of(records, grouped);
        return new JsonRecords(rows, columns, objects.get() < rows.size());
    }

}
