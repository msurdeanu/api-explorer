package org.apiexplorer.json;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A value together with its place in the answer. Two of them are never equal, not even with the same value.
 */
@Getter
@RequiredArgsConstructor
public final class JsonLocation {

    private static final Pattern SIMPLE_NAME = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]*");

    /** The place around this one, or null for the whole answer. */
    private final JsonLocation parent;
    /** The name of the property, or an empty text for an item of a list. */
    private final String name;
    /** The index in the parent. */
    private final int index;
    /** Null for what is inside a long list, which is read again each time. Millions of places may be kept at once. */
    @Getter(AccessLevel.NONE)
    private final JsonNode node;

    public static JsonLocation root(JsonNode node) {
        return new JsonLocation(null, "", 0, node);
    }

    public JsonNode getNode() {
        if (node != null) {
            return node;
        }
        final var around = parent.getNode();
        return around.isArray() ? around.get(index) : around.get(name);
    }

    /**
     * What is in an object or in a list.
     */
    public List<JsonLocation> children() {
        final var found = getNode();
        final var children = new ArrayList<JsonLocation>(found.size());
        if (found instanceof IndexedArray) {
            for (int i = 0; i < found.size(); i++) {
                children.add(inside("", i, null));
            }
        } else if (found.isObject()) {
            found.properties().forEach(property -> children.add(inside(property.getKey(), children.size(), property.getValue())));
        } else {
            found.values().forEach(value -> children.add(inside("", children.size(), value)));
        }
        return children;
    }

    /**
     * The objects and the lists with this name which have something in them. The name of a list inside another list is
     * {@link JsonShape#INNER_LIST}.
     */
    List<JsonLocation> containers(String searched) {
        final var found = getNode();
        if (found.isArray()) {
            return JsonShape.INNER_LIST.equals(searched) ? List.of(this) : List.of();
        }
        final var value = found.path(searched);
        return value.isContainer() && !value.isEmpty() ? List.of(inside(searched, 0, value)) : List.of();
    }

    /**
     * A property, or null when the object does not have it.
     */
    public JsonLocation child(String property) {
        final var value = getNode().get(property);
        return value == null ? null : new JsonLocation(this, property, 0, value);
    }

    /**
     * The place of a value which was found here.
     */
    JsonLocation inside(String property, int position, JsonNode value) {
        return new JsonLocation(this, property, position, node == null || node instanceof IndexedArray ? null : value);
    }

    /**
     * The name shown to the user.
     */
    public String label() {
        if (parent == null) {
            return "$";
        }
        return parent.getNode().isArray() ? "[" + index + "]" : name;
    }

    /**
     * The places from the whole answer to this one.
     */
    public List<JsonLocation> trail() {
        final var trail = new ArrayList<JsonLocation>();
        for (var place = this; place != null; place = place.parent) {
            trail.addFirst(place);
        }
        return trail;
    }

    /**
     * The place as JSONPath, such as {@code $.items[2].name}.
     */
    public String path() {
        final var path = new StringBuilder();
        for (final var place : trail()) {
            final var label = place.label();
            if (place.parent == null || place.parent.getNode().isArray()) {
                path.append(label);
            } else {
                path.append(step(label));
            }
        }
        return path.toString();
    }

    /**
     * A property as a step of a JSONPath.
     */
    static String step(String property) {
        return SIMPLE_NAME.matcher(property).matches() ? "." + property : "['" + property.replace("\\", "\\\\").replace("'", "\\'") + "']";
    }

}
