package org.apiexplorer.json;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.AbstractList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CancellationException;

/**
 * A long list which only knows where each item starts in the text of the answer. An item is read when it is needed and then
 * forgotten, so the list takes a few bytes for each item, instead of several times the size of the text. The same item
 * read twice gives two different nodes.
 */
final class IndexedArray extends ArrayNode {

    IndexedArray(ObjectReader reader, byte[] text, int start, int end, int[] starts) {
        super(JsonNodeFactory.instance, new Items(reader, text, start, end, starts));
    }

    private static final class Items extends AbstractList<JsonNode> {

        /** More than the rows in the window, which are asked for again and again. */
        private static final int MAX_CACHED = 256;

        private final ObjectReader reader;
        private final byte[] text;
        private final int start;
        private final int end;
        private final int[] starts;
        private final Map<Integer, JsonNode> cache = new LinkedHashMap<>(16, 0.75f, true) {

            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, JsonNode> eldest) {
                return size() > MAX_CACHED;
            }

        };

        private Items(ObjectReader reader, byte[] text, int start, int end, int[] starts) {
            this.reader = reader;
            this.text = text;
            this.start = start;
            this.end = end;
            this.starts = starts;
        }

        @Override
        public int size() {
            return starts.length;
        }

        @Override
        public JsonNode get(int index) {
            synchronized (cache) {
                return cache.computeIfAbsent(index, this::read);
            }
        }

        /**
         * Reads the whole list from its beginning, which is faster than one item at a time.
         */
        @Override
        public Iterator<JsonNode> iterator() {
            final var parser = reader.createParser(text, start, end - start);
            parser.nextToken();
            return new ItemIterator(parser);
        }

        private JsonNode read(int index) {
            try (var parser = reader.createParser(text, starts[index], findEnd(index) - starts[index])) {
                parser.nextToken();
                return reader.readTree(parser);
            }
        }

        /**
         * Where the comma or the bracket after an item is. A number must be read without it.
         */
        private int findEnd(int index) {
            if (index + 1 == starts.length) {
                return end - 1;
            }
            var place = starts[index + 1] - 1;
            while (text[place] != ',') {
                place--;
            }
            return place;
        }

        private final class ItemIterator implements Iterator<JsonNode> {

            private final JsonParser parser;
            private int next;

            private ItemIterator(JsonParser parser) {
                this.parser = parser;
            }

            @Override
            public boolean hasNext() {
                return next < starts.length;
            }

            @Override
            public JsonNode next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                if (Thread.currentThread().isInterrupted()) {
                    throw new CancellationException();
                }
                next++;
                parser.nextToken();
                return reader.readTree(parser);
            }

        }

    }

}
