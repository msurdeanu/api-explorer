package org.apiexplorer.openapi;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.MissingNode;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Makes up a value for a schema, to start a request from. It is made for a single value.
 */
public final class SchemaSampler {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final int MAX_DEPTH = 10;
    private static final int MAX_VALUES = 1500;

    private final Schemas schemas;
    /** The schemas around the current one: a schema inside itself is left out. */
    private final Set<JsonNode> open = Collections.newSetFromMap(new IdentityHashMap<>());
    private int values;

    private SchemaSampler(Schemas schemas) {
        this.schemas = schemas;
    }

    /**
     * A value for the schema, or a missing node when the schema does not say anything.
     */
    public static JsonNode sample(Schemas schemas, JsonNode schema) {
        return new SchemaSampler(schemas).sample(schema);
    }

    private JsonNode sample(JsonNode schema) {
        final var resolved = schemas.resolve(schema);
        values++;
        if (values > MAX_VALUES || open.size() > MAX_DEPTH || !open.add(resolved)) {
            return MissingNode.getInstance();
        }
        try {
            final var flat = schemas.flatten(resolved);
            final var example = schemas.example(flat);
            return example.isMissingNode() ? create(flat) : example;
        } finally {
            open.remove(resolved);
        }
    }

    private JsonNode create(JsonNode flat) {
        return switch (schemas.type(flat)) {
            case "object" -> createObject(flat);
            case "array" -> createArray(flat);
            case "integer", "number" -> flat.path("minimum").isNumber() ? flat.path("minimum") : NODES.numberNode(0);
            case "boolean" -> NODES.booleanNode(true);
            case "string" -> NODES.stringNode(createText(Schemas.text(flat, "format")));
            default -> MissingNode.getInstance();
        };
    }

    private JsonNode createObject(JsonNode flat) {
        final var object = NODES.objectNode();
        for (final var property : flat.path("properties").properties()) {
            // The server refuses or ignores what it alone may set
            if (!schemas.resolve(property.getValue()).path("readOnly").asBoolean(false)) {
                final var value = sample(property.getValue());
                if (!value.isMissingNode()) {
                    object.set(property.getKey(), value);
                }
            }
        }
        final var additional = flat.path("additionalProperties");
        if (object.isEmpty() && additional.isObject()) {
            final var value = sample(additional);
            if (!value.isMissingNode()) {
                object.set("key", value);
            }
        }
        return object;
    }

    private JsonNode createArray(JsonNode flat) {
        final var array = NODES.arrayNode();
        final var item = sample(flat.path("items"));
        if (!item.isMissingNode()) {
            array.add(item);
        }
        return array;
    }

    private static String createText(String format) {
        return switch (format) {
            case "date" -> "2026-01-31";
            case "date-time" -> "2026-01-31T10:15:30Z";
            case "time" -> "10:15:30";
            case "uuid" -> "3fa85f64-5717-4562-b3fc-2c963f66afa6";
            case "email" -> "user@example.com";
            case "uri", "url" -> "https://example.com";
            default -> "string";
        };
    }

}
