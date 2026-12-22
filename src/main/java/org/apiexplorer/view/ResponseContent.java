package org.apiexplorer.view;

import org.apiexplorer.http.ApiResponse;
import org.apiexplorer.json.JsonLocation;
import org.apiexplorer.json.JsonRecords;
import org.apiexplorer.json.JsonShape;

/**
 * An answer with what is needed to show it. A big one takes long to prepare, so it is not made on the thread of JavaFX.
 *
 * @param model   the parts of the answer, or null when it is not JSON
 * @param records what the table starts with
 * @param grouped whether the objects inside the records are groups of columns
 */
record ResponseContent(ApiResponse response, JsonShape model, JsonRecords records, boolean grouped) {

    private static final int LARGE_BODY = 300_000;

    static ResponseContent of(ApiResponse response, ViewSettings settings) {
        if (response.json() == null) {
            return new ResponseContent(response, null, JsonRecords.NONE, settings.groupColumns());
        }
        final var model = JsonShape.root(JsonLocation.root(response.json()));
        return new ResponseContent(response, model, JsonExplorer.readFirst(model, settings.groupColumns()), settings.groupColumns());
    }

    /**
     * Whether working with the whole answer would freeze the window.
     */
    boolean isLarge() {
        return response.body().length > LARGE_BODY;
    }

}
