package org.apiexplorer.json;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

import java.io.OutputStream;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reads JSON and writes it for people.
 */
public final class Json {

    private static final int PREVIEW_LENGTH = 70;
    private static final int PREVIEW_FIELDS = 8;
    private static final ObjectMapper MAPPER = JsonMapper.builder()
        // The numbers are shown exactly as they were received
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .build();
    /** Reads a value which may have others after it. */
    private static final ObjectReader ITEM_READER = MAPPER.reader().without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private Json() {
    }

    public static Optional<JsonNode> parse(String text) {
        return text.isBlank() ? Optional.empty() : read(reader -> reader.readTree(text));
    }

    /**
     * Reads a text in UTF-8, without making a copy of it.
     */
    public static Optional<JsonNode> parse(byte[] text) {
        return read(reader -> reader.readTree(text));
    }

    /**
     * Reads a big text in UTF-8, whose long lists take almost no memory besides the text. It is for an answer to look at:
     * what goes many times through all of it is slower than after {@link #parse(byte[])}.
     *
     * @param text it must not change afterwards
     */
    public static Optional<JsonNode> parseIndexed(byte[] text) {
        final var factory = new CompactNodeFactory();
        try {
            return Optional.ofNullable(new IndexedReader(text, factory, ITEM_READER.with(factory), ITEM_READER).read());
        } catch (JacksonException ignored) {
            // Another kind of text
            return Optional.empty();
        } finally {
            factory.finish();
        }
    }

    private static Optional<JsonNode> read(Function<ObjectReader, JsonNode> read) {
        final var factory = new CompactNodeFactory();
        try {
            return Optional.of(read.apply(MAPPER.reader().with(factory))).filter(node -> !node.isMissingNode());
        } catch (JacksonException ignored) {
            // Another kind of text
            return Optional.empty();
        } finally {
            factory.finish();
        }
    }

    /**
     * What is wrong with a text which should be JSON.
     */
    public static Optional<String> findError(String text) {
        try {
            MAPPER.readTree(text);
            return Optional.empty();
        } catch (JacksonException exception) {
            final var location = exception.getLocation();
            return Optional.of((location == null ? "" : "Line " + location.getLineNr() + ": ") + exception.getOriginalMessage());
        }
    }

    public static String pretty(JsonNode node) {
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(node);
    }

    /**
     * The whole value on a single line.
     */
    public static String compact(JsonNode node) {
        return MAPPER.writeValueAsString(node);
    }

    /**
     * A text as it is written between the quotes of a JSON text.
     */
    public static String escape(String text) {
        final var quoted = MAPPER.writeValueAsString(text);
        return quoted.substring(1, quoted.length() - 1);
    }

    static void writePretty(JsonNode node, OutputStream out) {
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(out, node);
    }

    /**
     * A value as it is shown in a cell: a text without quotes, and of an object or a list only the beginning.
     */
    public static String preview(JsonNode node) {
        if (!node.isContainer()) {
            return node.isNull() ? "null" : node.asString("");
        }
        if (node.isEmpty()) {
            return node.isArray() ? "no items" : "no fields";
        }
        final var text = node.isArray() ? previewList(node) : node.properties().stream().limit(PREVIEW_FIELDS)
            .map(property -> property.getKey() + ": " + shortPreview(property.getValue())).collect(Collectors.joining(", "));
        return cut(text);
    }

    /**
     * Also cuts each part of a preview, because a property may have a whole file in it.
     */
    private static String cut(String text) {
        return text.length() > PREVIEW_LENGTH ? text.substring(0, PREVIEW_LENGTH) + "…" : text;
    }

    public static String typeName(JsonNode node) {
        return switch (node.getNodeType()) {
            case ARRAY -> "array";
            case OBJECT, POJO -> "object";
            case BOOLEAN -> "boolean";
            case NUMBER -> node.isIntegralNumber() ? "integer" : "number";
            case NULL, MISSING -> "null";
            default -> "string";
        };
    }

    private static String previewList(JsonNode node) {
        final var count = node.size() + (node.size() == 1 ? " item" : " items");
        final var simple = node.values().stream().limit(PREVIEW_FIELDS).noneMatch(JsonNode::isContainer);
        return simple ? count + ": " + node.values().stream().limit(PREVIEW_FIELDS).map(item -> cut(preview(item))).collect(Collectors.joining(", ")) : count;
    }

    private static String shortPreview(JsonNode node) {
        return node.isObject() ? "{…}" : node.isArray() ? "[" + node.size() + "]" : cut(preview(node));
    }

}
