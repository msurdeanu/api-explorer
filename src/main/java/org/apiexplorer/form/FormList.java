package org.apiexplorer.form;

import org.apiexplorer.openapi.Schemas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * A list, whose items all have the same schema.
 */
public final class FormList extends FormValue {

    private final Schemas schemas;
    private final JsonNode itemSchema;
    private final JsonNode original;
    private final List<FormValue> items = new ArrayList<>();
    private boolean changed;

    FormList(Schemas schemas, JsonNode itemSchema, JsonNode original) {
        this.schemas = schemas;
        this.itemSchema = itemSchema;
        this.original = original;
        original.values().forEach(item -> items.add(create(schemas, itemSchema, item)));
    }

    public List<FormValue> items() {
        return List.copyOf(items);
    }

    public void add() {
        insert(items.size(), NOTHING);
    }

    /**
     * Adds an item like the given one, after it.
     */
    public void copy(FormValue item) {
        insert(items.indexOf(item) + 1, item.value());
    }

    public void remove(FormValue item) {
        items.remove(item);
        changed = true;
    }

    @Override
    public JsonNode value() {
        if (items.isEmpty()) {
            return changed && original.isMissingNode() ? NOTHING : changed ? JsonNodeFactory.instance.arrayNode() : original;
        }
        final var array = JsonNodeFactory.instance.arrayNode();
        for (final var item : items) {
            final var value = item.value();
            if (!value.isMissingNode()) {
                array.add(value);
            } else if (item instanceof FormObject) {
                // The user has added it, so it counts even while it is empty
                array.addObject();
            }
        }
        return array;
    }

    @Override
    void findMissing(String path, List<String> missing) {
        for (int i = 0; i < items.size(); i++) {
            items.get(i).findMissing(path.replaceFirst("\\.$", "") + "[" + i + "].", missing);
        }
    }

    private void insert(int index, JsonNode value) {
        items.add(index, create(schemas, itemSchema, value));
        changed = true;
    }

}
