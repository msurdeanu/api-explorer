package org.apiexplorer.storage;

import org.apiexplorer.domain.ApiException;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.api.StreamDataWriter;
import org.snakeyaml.engine.v2.api.lowlevel.Compose;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.representer.StandardRepresenter;
import org.snakeyaml.engine.v2.schema.FailsafeSchema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads and writes the small YAML files: those of a workspace, and those of the user.
 */
final class YamlText {

    /** Everything is a text, so that 007 or 1.10 written by hand without quotes is not changed. */
    private static final LoadSettings TEXTS = LoadSettings.builder().setSchema(new FailsafeSchema())
        .setTagConstructors(Map.of(Tag.NULL, _ -> "")).build();
    private static final LoadSettings WITH_COMMENTS = LoadSettings.builder().setParseComments(true).build();
    private static final DumpSettings OUTPUT = DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).setBestLineBreak("\n")
        .setSplitLines(false).setIndicatorIndent(2).setIndentWithIndicator(true).setDumpComments(true)
        // The path of a workspace may be a part of a name
        .setMaxSimpleKeyLength(1024).build();

    private YamlText() {
    }

    /**
     * The properties of a file, where each value is a text, a list or another map.
     */
    static Map<String, Object> read(String text) {
        return toMap(load(text));
    }

    static String text(Map<String, Object> properties, String name) {
        return properties.get(name) instanceof String value ? value.strip() : "";
    }

    static List<String> texts(Map<String, Object> properties, String name) {
        return properties.get(name) instanceof List<?> values ? values.stream().filter(Objects::nonNull).map(String::valueOf).toList() : List.of();
    }

    static Map<String, String> textMap(Map<String, Object> properties, String name) {
        final var result = new LinkedHashMap<String, String>();
        if (properties.get(name) instanceof Map<?, ?> values) {
            values.forEach((key, value) -> result.put(String.valueOf(key), value == null ? "" : String.valueOf(value)));
        }
        return result;
    }

    /**
     * A text which is kept as it is, with its spaces and its lines, or null when it is not there.
     */
    static String rawText(Map<String, Object> properties, String name) {
        return properties.get(name) instanceof String value ? value : null;
    }

    /**
     * The maps of texts inside a property, by their names.
     */
    static Map<String, Map<String, String>> textMaps(Map<String, Object> properties, String name) {
        final var result = new LinkedHashMap<String, Map<String, String>>();
        if (properties.get(name) instanceof Map<?, ?> values) {
            final var maps = toMap(values);
            maps.keySet().forEach(key -> result.put(key, textMap(maps, key)));
        }
        return result;
    }

    /**
     * The lists of texts inside a property, by their names.
     */
    static Map<String, List<String>> textsMap(Map<String, Object> properties, String name) {
        final var result = new LinkedHashMap<String, List<String>>();
        if (properties.get(name) instanceof Map<?, ?> values) {
            final var lists = toMap(values);
            lists.keySet().forEach(key -> result.put(key, texts(lists, key)));
        }
        return result;
    }

    /**
     * A list whose items have properties of their own.
     */
    static List<Map<String, Object>> maps(Map<String, Object> properties, String name) {
        return properties.get(name) instanceof List<?> values ? values.stream().filter(Map.class::isInstance).map(YamlText::toMap).toList() : List.of();
    }

    /**
     * The text of a file with other values in it. Everything else stays there: the comments, and what a newer version of
     * the application or a user added.
     *
     * @param previous the text to change, or null for a new file
     * @param values   the new values. Null takes a property out
     */
    static String update(String previous, Map<String, Object> values) {
        final var root = previous == null ? null : compose(previous);
        if (root == null) {
            final var present = new LinkedHashMap<>(values);
            present.values().removeIf(Objects::isNull);
            return (previous == null || previous.isBlank() ? "" : previous.stripTrailing() + "\n") + new Dump(OUTPUT).dumpToString(present);
        }
        put(root, values);
        final var output = new Output();
        new Dump(OUTPUT).dumpNode(root, output);
        return output.text.toString();
    }

    /**
     * The tree of a file, which has the comments too, or null when there is nothing in the file but comments.
     */
    private static MappingNode compose(String text) {
        // Also tells about a mistake
        if (read(text).isEmpty()) {
            return null;
        }
        return new Compose(WITH_COMMENTS).composeString(clean(text)).filter(MappingNode.class::isInstance).map(MappingNode.class::cast).orElse(null);
    }

    private static void put(MappingNode node, Map<?, ?> values) {
        final var tuples = new ArrayList<>(node.getValue());
        // A new property comes after the one which is before it in the values, or at the end. It never comes first, because
        // the comment at the top belongs to the property which is there now
        var position = -1;
        for (final var entry : values.entrySet()) {
            final var name = String.valueOf(entry.getKey());
            final var index = tuples.stream().map(YamlText::nameOf).toList().indexOf(name);
            if (entry.getValue() == null) {
                if (index >= 0) {
                    tuples.remove(index);
                    position -= index < position ? 1 : 0;
                }
            } else if (index >= 0) {
                final var tuple = tuples.get(index);
                tuples.set(index, new NodeTuple(tuple.getKeyNode(), replace(tuple.getValueNode(), entry.getValue())));
                position = index + 1;
            } else {
                position = position < 0 ? tuples.size() : position;
                tuples.add(position, new NodeTuple(represent(name), represent(entry.getValue())));
                position++;
            }
        }
        node.setValue(tuples);
    }

    private static Node replace(Node node, Object value) {
        if (node instanceof MappingNode mapping && value instanceof Map<?, ?> values) {
            mapping.setValue(mapping.getValue().stream().filter(tuple -> values.containsKey(nameOf(tuple))).toList());
            put(mapping, values);
            return node;
        }
        if (node instanceof ScalarNode scalar && scalar.getValue().equals(String.valueOf(value))
            || node instanceof SequenceNode sequence && sequence.getValue().stream().map(YamlText::scalarOf).toList().equals(value)) {
            return node;
        }
        final var changed = represent(value);
        changed.setInLineComments(node.getInLineComments());
        return changed;
    }

    private static Node represent(Object value) {
        return new StandardRepresenter(OUTPUT).represent(value);
    }

    private static String nameOf(NodeTuple tuple) {
        return scalarOf(tuple.getKeyNode());
    }

    private static String scalarOf(Node node) {
        return node instanceof ScalarNode scalar ? scalar.getValue() : "";
    }

    private static Object load(String text) {
        try {
            return new Load(TEXTS).loadFromString(clean(text));
        } catch (MarkedYamlEngineException exception) {
            final var line = exception.getProblemMark().map(mark -> "line " + (mark.getLine() + 1) + ": ").orElse("");
            throw new ApiException(line + exception.getProblem(), exception);
        } catch (YamlEngineException exception) {
            throw new ApiException(String.valueOf(exception.getMessage()), exception);
        }
    }

    private static String clean(String text) {
        // Some editors put a byte order mark at the beginning
        return text.replace("\uFEFF", "");
    }

    private static Map<String, Object> toMap(Object value) {
        final var properties = new LinkedHashMap<String, Object>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, content) -> properties.put(String.valueOf(key), content));
        } else if (value != null && !"".equals(value)) {
            throw new ApiException("it must have a name and a value on each line, such as name: Orders");
        }
        return properties;
    }

    private static final class Output implements StreamDataWriter {

        private final StringBuilder text = new StringBuilder();

        @Override
        public void write(String part) {
            text.append(part);
        }

        @Override
        public void write(String part, int offset, int length) {
            text.append(part, offset, offset + length);
        }

    }

}
