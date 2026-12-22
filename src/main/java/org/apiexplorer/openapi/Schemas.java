package org.apiexplorer.openapi;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads the schemas of a document. The references are followed only when needed, because a schema may contain itself.
 */
public final class Schemas {

    private static final String REFERENCE = "$ref";
    private static final String PROPERTIES = "properties";
    private static final String REQUIRED = "required";
    private static final String ALL_OF = "allOf";
    private static final List<String> ALTERNATIVES = List.of("oneOf", "anyOf");
    private static final int MAX_DEPTH = 12;

    private final JsonNode document;

    public Schemas(JsonNode document) {
        this.document = document;
    }

    /**
     * Follows the references, or gives a missing node for one which leads nowhere or to another file.
     */
    public JsonNode resolve(JsonNode node) {
        var found = node;
        for (int i = 0; i < MAX_DEPTH && found.has(REFERENCE); i++) {
            found = find(text(found, REFERENCE));
        }
        return found.has(REFERENCE) ? MissingNode.getInstance() : found;
    }

    /**
     * The schema with the parts of its {@code allOf} put together. Of the alternatives in {@code oneOf} and
     * {@code anyOf}, it is the first which is not null.
     */
    public JsonNode flatten(JsonNode schema) {
        return flattenAt(schema, 0);
    }

    /**
     * The type of a schema already flattened.
     */
    public String type(JsonNode flat) {
        final var declared = flat.path("type");
        if (declared.isArray()) {
            return declared.values().stream().map(type -> type.asString("")).filter(type -> !"null".equals(type)).findFirst().orElse("");
        }
        if (declared.isString()) {
            return declared.asString();
        }
        if (flat.has(PROPERTIES) || flat.path("additionalProperties").isObject()) {
            return "object";
        }
        if (flat.has("items")) {
            return "array";
        }
        return flat.has("enum") ? "string" : "";
    }

    /**
     * The type as shown to the user, such as {@code array<Pet>} or {@code string (date-time)}.
     */
    public String describe(JsonNode schema) {
        return describeAt(schema, 0);
    }

    public Set<String> required(JsonNode flat) {
        final var names = new LinkedHashSet<String>();
        if (flat.path(REQUIRED).isArray()) {
            flat.path(REQUIRED).values().forEach(name -> names.add(name.asString("")));
        }
        return names;
    }

    /**
     * The example of a schema already flattened, or what else the document says about a usual value. Else a missing node.
     */
    public JsonNode example(JsonNode flat) {
        for (final var key : List.of("example", "default", "const")) {
            if (flat.hasNonNull(key)) {
                return flat.path(key);
            }
        }
        final var examples = flat.path("examples");
        return examples.isArray() && !examples.isEmpty() ? examples.path(0) : flat.path("enum").path(0);
    }

    static String text(JsonNode node, String key) {
        final var value = node.path(key);
        return value.isValueNode() && !value.isNull() ? value.asString("") : "";
    }

    private String describeAt(JsonNode schema, int depth) {
        if (depth > MAX_DEPTH) {
            return "…";
        }
        final var name = referenceName(schema);
        if (!name.isEmpty()) {
            return name;
        }
        for (final var key : ALTERNATIVES) {
            if (schema.path(key).isArray() && !schema.has(PROPERTIES)) {
                return String.join(" | ", schema.path(key).values().stream().map(part -> describeAt(part, depth + 1)).distinct().toList());
            }
        }
        return describeFlat(flatten(schema), depth);
    }

    private String describeFlat(JsonNode flat, int depth) {
        final var type = type(flat);
        if ("array".equals(type)) {
            return "array<" + describeAt(flat.path("items"), depth + 1) + ">";
        }
        if ("object".equals(type) && !flat.has(PROPERTIES) && flat.path("additionalProperties").isObject()) {
            return "map<" + describeAt(flat.path("additionalProperties"), depth + 1) + ">";
        }
        final var format = text(flat, "format");
        return (type.isEmpty() ? "any" : type) + (format.isEmpty() ? "" : " (" + format + ")");
    }

    private JsonNode flattenAt(JsonNode schema, int depth) {
        final var resolved = resolve(schema);
        if (depth > MAX_DEPTH) {
            return resolved;
        }
        if (resolved.path(ALL_OF).isArray()) {
            return merge(resolved, depth);
        }
        if (resolved.has(PROPERTIES) || resolved.has("type")) {
            return resolved;
        }
        for (final var key : ALTERNATIVES) {
            for (final var alternative : resolved.path(key).values()) {
                if (!"null".equals(text(alternative, "type"))) {
                    return withOwnKeys(flattenAt(alternative, depth + 1), resolved);
                }
            }
        }
        return resolved;
    }

    private JsonNode merge(JsonNode schema, int depth) {
        final var merged = JsonNodeFactory.instance.objectNode();
        final var properties = JsonNodeFactory.instance.objectNode();
        final var required = new LinkedHashSet<String>();
        for (final var part : schema.path(ALL_OF).values()) {
            final var flat = flattenAt(part, depth + 1);
            copy(flat, merged);
            copy(flat.path(PROPERTIES), properties);
            required.addAll(required(flat));
        }
        copy(schema, merged);
        copy(schema.path(PROPERTIES), properties);
        required.addAll(required(schema));
        merged.remove(ALL_OF);
        if (!properties.isEmpty()) {
            merged.set(PROPERTIES, properties);
        }
        final var names = merged.putArray(REQUIRED);
        required.forEach(names::add);
        return merged;
    }

    /**
     * The default value and the description may be next to the alternatives, not inside them.
     */
    private static JsonNode withOwnKeys(JsonNode alternative, JsonNode schema) {
        if (!alternative.isObject()) {
            return alternative;
        }
        final var result = JsonNodeFactory.instance.objectNode();
        copy(alternative, result);
        for (final var key : List.of("description", "default", "example", "examples")) {
            if (schema.has(key)) {
                result.set(key, schema.path(key));
            }
        }
        return result;
    }

    private static void copy(JsonNode from, ObjectNode to) {
        from.properties().forEach(property -> to.set(property.getKey(), property.getValue()));
    }

    private static String referenceName(JsonNode schema) {
        final var reference = text(schema, REFERENCE);
        return decode(reference.substring(reference.lastIndexOf('/') + 1));
    }

    private JsonNode find(String reference) {
        return reference.startsWith("#/") ? document.at(decode(reference.substring(1))) : MissingNode.getInstance();
    }

    private static String decode(String text) {
        try {
            return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            // A percent sign which is only a percent sign
            return text;
        }
    }

}
