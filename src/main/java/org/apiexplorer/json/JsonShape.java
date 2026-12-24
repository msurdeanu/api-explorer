package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.SequencedCollection;
import java.util.SequencedMap;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A part of the model of an answer, no matter how many times it is in the data: the orders of all the customers are a
 * single part. So the outline of an answer is as small as its model.
 */
public final class JsonShape {

    /** The name of the lists which are directly in another list. */
    static final String INNER_LIST = "[ ]";

    /** The usual names of the list, or of what is around the list, in an answer which also has the page and the total. */
    private static final Set<String> WRAPPERS = Set.of("content", "items", "data", "results", "result", "records", "rows", "list", "value", "values",
        "entries", "elements", "_embedded", "response", "hits");
    /** An object with more parts than this is a dictionary, not a model. */
    private static final int MAX_CHILDREN = 60;

    private final JsonShape parent;
    private final String name;
    private final SequencedMap<String, JsonShape> children = new LinkedHashMap<>();
    /** The first place where this part is. The others are looked for again when they are needed, to save memory. */
    private final JsonLocation first;
    private int count;
    private int size;
    private boolean list;

    private JsonShape(JsonShape parent, String name, JsonLocation first) {
        this.parent = parent;
        this.name = name;
        this.first = first;
    }

    /**
     * Finds all the parts of an answer, which takes long for a big one.
     */
    public static JsonShape root(JsonLocation root) {
        final var shape = new JsonShape(null, "", root);
        shape.add(root, root.getNode());
        return shape;
    }

    public JsonShape parent() {
        return parent;
    }

    public String name() {
        return name;
    }

    /**
     * The only place where this part is in the answer, if there is only one.
     */
    public Optional<JsonLocation> single() {
        return count == 1 ? Optional.of(first) : Optional.empty();
    }

    public boolean isList() {
        return list;
    }

    /**
     * All the records of this part: the items of all the lists, and the objects which are not in a list.
     */
    public List<JsonLocation> records() {
        final var records = new ArrayList<JsonLocation>(size);
        findContainers().forEach(container -> {
            if (container.getNode().isArray()) {
                records.addAll(container.children());
            } else {
                records.add(container);
            }
        });
        return records;
    }

    public int size() {
        return size;
    }

    /**
     * The parts inside this one which have something in them.
     */
    public SequencedCollection<JsonShape> children() {
        return children.sequencedValues();
    }

    private List<JsonLocation> findContainers() {
        return parent == null ? List.of(first) : parent.records().stream().flatMap(place -> place.containers(name).stream()).toList();
    }

    private void add(JsonLocation place, JsonNode container) {
        count++;
        if (container.isArray()) {
            list = true;
            size += container.size();
            var index = 0;
            for (final var item : container.values()) {
                addRecord(place.inside("", index++, item), item);
            }
        } else {
            size++;
            addRecord(place, container);
        }
    }

    private void addRecord(JsonLocation place, JsonNode item) {
        if (item.isArray()) {
            addChild(INNER_LIST, place, item);
            return;
        }
        for (final var property : item.properties()) {
            if (property.getValue().isContainer() && !property.getValue().isEmpty()) {
                addChild(property.getKey(), place.inside(property.getKey(), 0, property.getValue()), property.getValue());
            }
        }
    }

    private void addChild(String property, JsonLocation place, JsonNode container) {
        if (!children.containsKey(property) && children.size() < MAX_CHILDREN) {
            children.put(property, new JsonShape(this, property, place));
        }
        final var child = children.get(property);
        if (child != null) {
            child.add(place, container);
        }
    }

    /**
     * The part which a place of the answer belongs to.
     */
    public JsonShape find(JsonLocation location) {
        var shape = this;
        for (final var place : location.trail()) {
            if (!place.getNode().isContainer() || place.getParent() == null) {
                continue;
            }
            final var inList = place.getParent().getNode().isArray();
            if (inList && place.getNode().isObject()) {
                // An object is a record of the list around it
                continue;
            }
            final var searched = inList ? INNER_LIST : place.getName();
            final var next = shape.children.values().stream().filter(child -> child.name.equals(searched)).findFirst();
            if (next.isEmpty()) {
                return shape;
            }
            shape = next.get();
        }
        return shape;
    }

    /**
     * What the user most probably wants to see first: the list inside the usual wrappers, else this part itself.
     */
    public JsonShape findMain() {
        if (isList()) {
            return this;
        }
        final var candidates = children.values().stream().filter(child -> WRAPPERS.contains(child.name) || "_embedded".equals(name)).toList();
        if (candidates.size() != 1) {
            return this;
        }
        final var main = candidates.getFirst().findMain();
        return main.isList() ? main : this;
    }

    /**
     * The JSONPath which finds the records of this part, such as {@code $.items[*].lines[*]}.
     */
    public String path() {
        return trail().stream().map(shape -> (shape.parent == null ? "$" : INNER_LIST.equals(shape.name) ? "" : JsonLocation.step(shape.name))
            + (shape.list ? "[*]" : "")).collect(Collectors.joining());
    }

    public List<JsonShape> trail() {
        final var trail = new ArrayList<JsonShape>();
        for (var shape = this; shape != null; shape = shape.parent) {
            trail.addFirst(shape);
        }
        return trail;
    }

}
