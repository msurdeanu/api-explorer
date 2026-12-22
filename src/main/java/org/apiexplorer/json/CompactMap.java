package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * The properties of an object, in their order, in less than half of the memory of a {@link LinkedHashMap}. An answer may
 * have millions of small objects. Nothing can be removed from it.
 */
final class CompactMap extends AbstractMap<String, JsonNode> {

    /** With more properties than this, looking at them one by one is slower than a hash. */
    private static final int MAX_SMALL = 16;

    /** A name, its value, the next name and so on. */
    private Object[] entries = new Object[8];
    private int size;
    /** Has all the properties, in place of the entries, when they are many. */
    private Map<String, JsonNode> large;

    @Override
    public int size() {
        return large == null ? size : large.size();
    }

    @Override
    public boolean containsKey(Object name) {
        return large == null ? find(name) >= 0 : large.containsKey(name);
    }

    @Override
    public JsonNode get(Object name) {
        if (large != null) {
            return large.get(name);
        }
        final var index = find(name);
        return index < 0 ? null : value(index);
    }

    @Override
    public JsonNode put(String name, JsonNode value) {
        if (large != null) {
            return large.put(name, value);
        }
        final var index = find(name);
        if (index >= 0) {
            final var previous = value(index);
            entries[2 * index + 1] = value;
            return previous;
        }
        if (size == MAX_SMALL) {
            final var all = new LinkedHashMap<>(this);
            all.put(name, value);
            large = all;
            entries = null;
            return null;
        }
        if (2 * size == entries.length) {
            entries = Arrays.copyOf(entries, 2 * entries.length);
        }
        entries[2 * size] = name;
        entries[2 * size + 1] = value;
        size++;
        return null;
    }

    @Override
    public Set<Entry<String, JsonNode>> entrySet() {
        return large == null ? new Entries() : large.entrySet();
    }

    private int find(Object name) {
        for (int i = 0; i < size; i++) {
            if (entries[2 * i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    private JsonNode value(int index) {
        return (JsonNode) entries[2 * index + 1];
    }

    private final class Entries extends AbstractSet<Entry<String, JsonNode>> {

        @Override
        public int size() {
            return size;
        }

        @Override
        public Iterator<Entry<String, JsonNode>> iterator() {
            return new Iterator<>() {

                private int next;

                @Override
                public boolean hasNext() {
                    return next < size;
                }

                @Override
                public Entry<String, JsonNode> next() {
                    if (next >= size) {
                        throw new NoSuchElementException();
                    }
                    return new SimpleImmutableEntry<>((String) entries[2 * next], value(next++));
                }

            };
        }

    }

}
