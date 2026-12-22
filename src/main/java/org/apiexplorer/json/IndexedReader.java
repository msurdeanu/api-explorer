package org.apiexplorer.json;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.Arrays;

/**
 * Reads a big answer so that its long lists stay in the text, see {@link IndexedArray}. The rest becomes nodes, as usual.
 */
final class IndexedReader {

    /** A shorter list is read whole. */
    private static final int MIN_ITEMS = 500;

    private final byte[] text;
    private final JsonNodeFactory factory;
    private final ObjectReader reader;
    private final ObjectReader itemReader;

    /**
     * Creates the reader of a single answer.
     *
     * @param text       in UTF-8. It must not change afterwards
     * @param reader     for what is read now
     * @param itemReader for the items which are read later, by any thread
     */
    IndexedReader(byte[] text, JsonNodeFactory factory, ObjectReader reader, ObjectReader itemReader) {
        this.text = text;
        this.factory = factory;
        this.reader = reader;
        this.itemReader = itemReader;
    }

    /**
     * The whole answer, or null when there is something else after the first value.
     */
    JsonNode read() {
        try (var parser = reader.createParser(text)) {
            if (parser.nextToken() == null) {
                return null;
            }
            final var value = readValue(parser);
            return parser.nextToken() == null ? value : null;
        }
    }

    private JsonNode readValue(JsonParser parser) {
        if (parser.currentToken() == JsonToken.START_ARRAY) {
            return readArray(parser);
        }
        if (parser.currentToken() != JsonToken.START_OBJECT) {
            return reader.readTree(parser);
        }
        final var object = factory.objectNode();
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            final var name = parser.currentName();
            parser.nextToken();
            object.set(name, readValue(parser));
        }
        return object;
    }

    private ArrayNode readArray(JsonParser parser) {
        final var start = position(parser);
        final var items = factory.arrayNode();
        var starts = new int[16];
        var count = 0;
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            if (count == starts.length) {
                starts = Arrays.copyOf(starts, 2 * count);
            }
            starts[count++] = position(parser);
            if (count < MIN_ITEMS) {
                items.add(readValue(parser));
            } else {
                // The first ones are not needed either, now that the list is known to be long
                items.removeAll();
                parser.skipChildren();
            }
        }
        return count < MIN_ITEMS ? items : new IndexedArray(itemReader, text, start, position(parser) + 1, Arrays.copyOf(starts, count));
    }

    private static int position(JsonParser parser) {
        return (int) parser.currentTokenLocation().getByteOffset();
    }

}
