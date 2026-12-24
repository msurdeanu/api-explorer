package org.apiexplorer.view;

import lombok.Getter;
import lombok.Setter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the user has written above the tables of an endpoint, which counts for its next answer too.
 */
@Getter
final class TableInput {

    /** What is written in the filter of each table, by the names which lead to it. */
    private final Map<List<String>, String> filters = new HashMap<>();
    /** What is written in the field of the JSONPath, also when it is not finished yet. */
    @Setter
    private String expression = "";
    /** Whether the field of the JSONPath is open. */
    @Setter
    private boolean finding;
    /** Whether something was looked for since the field is open, so that the next answer starts with it. */
    @Setter
    private boolean found;

}
