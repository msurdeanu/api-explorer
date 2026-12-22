package org.apiexplorer.form;

import org.apiexplorer.http.BodyText;
import org.apiexplorer.openapi.Schemas;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * The form of a whole JSON body.
 */
public record BodyForm(FormValue root) {

    /**
     * Makes the form after the schema of the body.
     *
     * @param value what is already filled in, or a missing node
     */
    public static BodyForm create(Schemas schemas, JsonNode schema, JsonNode value) {
        return new BodyForm(FormValue.create(schemas, schema, value));
    }

    /**
     * The body as it is sent. With nothing filled in, an object is still an object.
     */
    public String text() {
        final var value = root.value();
        return value.isMissingNode() ? root instanceof FormObject ? "{}" : root instanceof FormList ? "[]" : "" : BodyText.write(value);
    }

    /**
     * The paths of the required properties which are not filled in.
     */
    public List<String> missing() {
        final var missing = new ArrayList<String>();
        root.findMissing("", missing);
        return missing;
    }

}
