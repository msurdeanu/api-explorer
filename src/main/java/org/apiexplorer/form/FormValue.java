package org.apiexplorer.form;

import org.apiexplorer.http.BodyText;
import org.apiexplorer.openapi.Schemas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

import java.util.List;

/**
 * A part of a JSON body which is filled in as a form. What the user does not touch stays exactly as it was, also when the
 * schema does not know it.
 */
public abstract sealed class FormValue permits FormObject, FormList, FormText, FormJson {

    static final JsonNode NOTHING = MissingNode.getInstance();
    private static final String OBJECT = "object";
    private static final String ARRAY = "array";
    /** A longer list is easier to change as a text. */
    private static final int MAX_ITEMS = 100;

    /**
     * Makes the form of a value.
     *
     * @param schema may say nothing, and then the form is made after the value
     * @param value  what is already filled in, or a missing node
     */
    public static FormValue create(Schemas schemas, JsonNode schema, JsonNode value) {
        final var flat = schemas.flatten(schema);
        final var type = schemas.type(flat);
        final var empty = value.isMissingNode() || value.isNull();
        // What is already there says more than the schema
        final var kind = value.isObject() ? OBJECT : value.isArray() ? ARRAY : empty ? type : "";
        final var known = kind.equals(type) ? flat : NOTHING;
        if (OBJECT.equals(kind)) {
            return new FormObject(schemas, known, value);
        }
        if (ARRAY.equals(kind)) {
            return value.size() > MAX_ITEMS ? new FormJson(value) : new FormList(schemas, known.path("items"), value);
        }
        return createSimple(schemas, flat, List.of(OBJECT, ARRAY).contains(type) ? "" : type, value);
    }

    private static FormValue createSimple(Schemas schemas, JsonNode flat, String type, JsonNode value) {
        // Without a type, a variable may stand for a whole object
        final var unknown = type.isEmpty() && (value.isMissingNode() || value.isNull() || BodyText.isMarked(value));
        return unknown ? new FormJson(value) : new FormText(schemas, flat, type, value);
    }

    /**
     * What is filled in, or a missing node when nothing is, because an empty field is not sent.
     */
    public abstract JsonNode value();

    /**
     * Finds the required properties which are not filled in, by their paths.
     */
    void findMissing(String path, List<String> missing) {
        // Only an object has any
    }

}
