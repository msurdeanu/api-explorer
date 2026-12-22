package org.apiexplorer.form;

import lombok.Getter;
import org.apiexplorer.openapi.Schemas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * An object, with those of its properties which the schema knows, and with others.
 */
public final class FormObject extends FormValue {

    private final Schemas schemas;
    private final JsonNode schema;
    private final JsonNode original;
    /** Made when it is needed, because a schema may contain itself. */
    private List<Property> properties;

    FormObject(Schemas schemas, JsonNode schema, JsonNode original) {
        this.schemas = schemas;
        this.schema = schema;
        this.original = original;
    }

    public List<Property> properties() {
        if (properties == null) {
            properties = createProperties();
        }
        return List.copyOf(properties);
    }

    /**
     * Whether the user may add properties with any name.
     */
    public boolean isOpen() {
        final var additional = schema.path("additionalProperties");
        return additional.isObject() || additional.asBoolean(schema.path("properties").isEmpty());
    }

    public void add() {
        properties();
        properties.add(new Property("", false, true, "", create(schemas, additionalSchema(), NOTHING), schemas.describe(additionalSchema())));
    }

    public void remove(Property property) {
        properties();
        properties.remove(property);
    }

    /**
     * Whether there is something in it already.
     */
    public boolean isFilled() {
        return properties == null ? original.isObject() && !original.isEmpty() : value().isObject();
    }

    @Override
    public JsonNode value() {
        if (properties == null) {
            return original;
        }
        final var object = JsonNodeFactory.instance.objectNode();
        for (final var property : properties) {
            final var value = property.value.value();
            if (!value.isMissingNode() && !property.name.isBlank()) {
                object.set(property.name.strip(), value);
            }
        }
        // An empty object, or null, was written there by somebody
        return object.isEmpty() ? original.isObject() && !original.isEmpty() ? NOTHING : original : object;
    }

    @Override
    void findMissing(String path, List<String> missing) {
        for (final var property : properties()) {
            final var name = path + property.name;
            if (!property.value.value().isMissingNode()) {
                property.value.findMissing(name + ".", missing);
            } else if (property.required) {
                missing.add(name);
            }
        }
    }

    private List<Property> createProperties() {
        final var result = new ArrayList<Property>();
        final var required = schemas.required(schema);
        for (final var known : schema.path("properties").properties()) {
            final var value = original.path(known.getKey());
            final var flat = schemas.flatten(known.getValue());
            // The server refuses or ignores what it alone may set
            if (!value.isMissingNode() || !isReadOnly(known.getValue(), flat)) {
                result.add(new Property(known.getKey(), required.contains(known.getKey()), false, flat.path("description").asString("").strip(),
                    create(schemas, known.getValue(), value), schemas.describe(known.getValue())));
            }
        }
        for (final var other : original.properties()) {
            if (!schema.path("properties").has(other.getKey())) {
                final var value = create(schemas, additionalSchema(), other.getValue());
                result.add(new Property(other.getKey(), false, true, "", value, schemas.describe(additionalSchema())));
            }
        }
        return result;
    }

    private static boolean isReadOnly(JsonNode property, JsonNode flat) {
        return property.path("readOnly").asBoolean(false) || flat.path("readOnly").asBoolean(false);
    }

    private JsonNode additionalSchema() {
        final var additional = schema.path("additionalProperties");
        return additional.isObject() ? additional : NOTHING;
    }

    /**
     * A property of the object.
     */
    @Getter
    public static final class Property {

        private String name;
        private final boolean required;
        /** Whether it is not in the schema, so that its name can be changed. */
        private final boolean free;
        private final String description;
        private final FormValue value;
        private final String type;

        private Property(String name, boolean required, boolean free, String description, FormValue value, String type) {
            this.name = name;
            this.required = required;
            this.free = free;
            this.description = description;
            this.value = value;
            this.type = type;
        }

        public void rename(String newName) {
            name = newName;
        }

    }

}
