package org.apiexplorer.export;

import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonLocation;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.function.Function;

/**
 * The columns and the rows to put in a file, as they are in a table.
 *
 * @param cells the values of a row, one for each title. Null is for what the row does not have. It is called once for each row
 */
public record ExportTable(List<String> titles, List<JsonLocation> rows, Function<JsonLocation, List<JsonNode>> cells) {

    /**
     * The whole value, where an object or a list is written as JSON.
     */
    static String textOf(JsonNode value) {
        if (value == null || value.isNull()) {
            return "";
        }
        return value.isContainer() ? Json.compact(value) : value.asString("");
    }

}
