package org.apiexplorer.json;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

import java.util.HashMap;
import java.util.Map;

/**
 * Makes the values of a single answer so that they take less memory: with compact objects, and with a single copy of the
 * short texts which are met again and again, such as a status.
 */
final class CompactNodeFactory extends JsonNodeFactory {

    private static final int MAX_SHARED_LENGTH = 40;
    private static final int MAX_SHARED = 20_000;

    private final transient Map<String, StringNode> shared = new HashMap<>();

    @Override
    public ObjectNode objectNode() {
        return new ObjectNode(this, new CompactMap());
    }

    @Override
    public StringNode stringNode(String text) {
        if (text == null || text.length() > MAX_SHARED_LENGTH) {
            return super.stringNode(text);
        }
        final var known = shared.get(text);
        if (known != null) {
            return known;
        }
        final var created = super.stringNode(text);
        if (shared.size() < MAX_SHARED) {
            shared.put(text, created);
        }
        return created;
    }

    /**
     * Forgets the texts, after the whole answer is read. Its objects keep their factory.
     */
    void finish() {
        shared.clear();
    }

}
