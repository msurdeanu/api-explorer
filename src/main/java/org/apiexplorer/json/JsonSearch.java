package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A text looked for in the names and in the values of an answer. The answer is read once, when the search is made.
 */
public final class JsonSearch {

    /** Finds nothing and hides nothing. */
    public static final JsonSearch NONE = new JsonSearch("");

    private final String text;
    /** The objects and the lists which have a match in them, at any depth, but only in their names. */
    private final Set<JsonNode> withMatches = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<JsonNode> withValueMatches = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Whether each name matches. The same names are in all the objects. */
    private final Map<String, Boolean> names = new ConcurrentHashMap<>();
    /** The long lists, which do not keep their items. */
    private final Map<JsonNode, Items> indexed = new IdentityHashMap<>();
    private int count;

    private JsonSearch(String text) {
        this.text = text;
    }

    public static JsonSearch of(JsonNode root, String text) {
        final var stripped = text.strip().toLowerCase(Locale.ROOT);
        if (stripped.isEmpty()) {
            return NONE;
        }
        final var search = new JsonSearch(stripped);
        search.count = search.new Visit(true).start(root);
        return search;
    }

    public boolean isActive() {
        return !text.isEmpty();
    }

    /**
     * How many names and values match.
     */
    public int count() {
        return count;
    }

    public boolean matchesName(String name) {
        return isActive() && contains(name, text);
    }

    /**
     * Whether a value matches, or has a match in it.
     */
    public boolean matchesIn(JsonLocation location) {
        return isActive() && find(location) != Found.NOTHING;
    }

    boolean matchesIn(JsonNode node) {
        return isActive() && find(node) != Found.NOTHING;
    }

    /**
     * The rows of a table to show. A name is usually in every row, so it counts only when no value matches.
     */
    public List<JsonLocation> filterRows(List<JsonLocation> rows) {
        if (!isActive()) {
            return rows;
        }
        final var byValue = rows.stream().filter(row -> find(row) == Found.IN_VALUE || matchesName(row.getName())).toList();
        return byValue.isEmpty() ? rows.stream().filter(row -> find(row) != Found.NOTHING).toList() : byValue;
    }

    private Found find(JsonLocation location) {
        if (!indexed.isEmpty() && location.getParent() != null) {
            final var items = indexed.get(location.getParent().getNode());
            if (items != null) {
                return items.get(location.getIndex());
            }
        }
        return find(location.getNode());
    }

    private Found find(JsonNode node) {
        if (withValueMatches.contains(node)) {
            return Found.IN_VALUE;
        }
        if (withMatches.contains(node)) {
            return Found.IN_NAME;
        }
        // What is inside a long list is read again each time, so only its items are remembered, and they are small
        return node.isContainer() && indexed.isEmpty() ? Found.NOTHING : new Visit(false).visit(node);
    }

    private boolean matchesValue(JsonNode node) {
        return isActive() && contains(Json.preview(node), text);
    }

    /**
     * Whether a text has another one in it, no matter the case. It makes no copy, because it looks at all the values.
     *
     * @param searched in small letters
     */
    static boolean contains(String value, String searched) {
        final var first = searched.isEmpty() ? 0 : searched.charAt(0);
        for (int i = 0; i <= value.length() - searched.length(); i++) {
            if (searched.isEmpty() || Character.toLowerCase(value.charAt(i)) == first && value.regionMatches(true, i, searched, 0, searched.length())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Goes through a value and everything in it.
     */
    private final class Visit {

        /** Whether to remember what was found. */
        private boolean remembering;
        private int matches;

        private Visit(boolean remembering) {
            this.remembering = remembering;
        }

        private int start(JsonNode root) {
            visit(root);
            return matches;
        }

        private Found visit(JsonNode node) {
            if (!node.isContainer()) {
                final var found = matchesValue(node);
                matches += found ? 1 : 0;
                return found ? Found.IN_VALUE : Found.NOTHING;
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException();
            }
            final var found = node.isObject() ? visitObject(node) : node instanceof IndexedArray ? visitIndexed(node) : visitItems(node);
            if (remembering && found != Found.NOTHING) {
                (found == Found.IN_VALUE ? withValueMatches : withMatches).add(node);
            }
            return found;
        }

        private Found visitObject(JsonNode node) {
            var found = Found.NOTHING;
            for (final var property : node.properties()) {
                if (names.computeIfAbsent(property.getKey(), JsonSearch.this::matchesName)) {
                    matches++;
                    found = found.and(Found.IN_NAME);
                }
                found = found.and(visit(property.getValue()));
            }
            return found;
        }

        private Found visitItems(JsonNode node) {
            var found = Found.NOTHING;
            for (final var value : node.values()) {
                found = found.and(visit(value));
            }
            return found;
        }

        private Found visitIndexed(JsonNode node) {
            final var known = indexed.get(node);
            if (known != null) {
                return known.all;
            }
            final var before = remembering;
            remembering = false;
            final var items = new Items();
            var index = 0;
            for (final var value : node.values()) {
                items.add(index++, visit(value));
            }
            remembering = before;
            if (remembering) {
                indexed.put(node, items);
            }
            return items.all;
        }

    }

    /**
     * What was found in each item of a long list.
     */
    private static final class Items {

        private final BitSet inValue = new BitSet();
        private final BitSet inName = new BitSet();
        private Found all = Found.NOTHING;

        private void add(int index, Found found) {
            inValue.set(index, found == Found.IN_VALUE);
            inName.set(index, found == Found.IN_NAME);
            all = all.and(found);
        }

        private Found get(int index) {
            return inValue.get(index) ? Found.IN_VALUE : inName.get(index) ? Found.IN_NAME : Found.NOTHING;
        }

    }

    /** What is in a value, from the weakest match to the strongest one. */
    private enum Found {

        NOTHING,
        IN_NAME,
        IN_VALUE;

        private Found and(Found other) {
            return compareTo(other) >= 0 ? this : other;
        }

    }

}
