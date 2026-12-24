package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compares two answers. The order of the properties does not count, and 1 is the same as 1.0.
 */
public final class JsonDiff {

    /** What usually identifies an item, the surest first. */
    private static final List<String> IDENTIFIERS = List.of("id", "_id", "uuid", "guid", "key", "code", "name");
    /** The size of the largest table made to find what two lists have in common. */
    private static final long MAX_ALIGNMENT = 4_000_000;

    private final ListMatching matching;

    private JsonDiff(ListMatching matching) {
        this.matching = matching;
    }

    /**
     * Compares two values.
     *
     * @param ignored the names of the properties left out, at any depth, no matter their case
     */
    public static Difference compare(JsonNode first, JsonNode second, Set<String> ignored, ListMatching matching) {
        final var names = ignored.stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        return new JsonDiff(matching).compareValues("$", strip(first, names), strip(second, names));
    }

    /**
     * The properties which may identify the items of a list in one of the two values.
     */
    public static Set<String> findIdentifiers(JsonNode first, JsonNode second) {
        final var names = new TreeSet<String>();
        collectIdentifiers(first, names);
        collectIdentifiers(second, names);
        return names;
    }

    private Difference compareValues(String name, JsonNode first, JsonNode second) {
        checkInterrupt();
        if (first == null || second == null) {
            return createSingle(name, first, second);
        }
        if (first.isContainer() && !first.isEmpty() && first.equals(second)) {
            return new Difference(name, Difference.Kind.SAME, first, second, new SameChildren(name, first, second), false);
        }
        return compareInside(name, first, second);
    }

    private Difference compareInside(String name, JsonNode first, JsonNode second) {
        if (first.isObject() && second.isObject()) {
            final var names = new LinkedHashSet<>(first.propertyNames());
            names.addAll(second.propertyNames());
            return createContainer(name, first, second, names.stream().map(key -> compareValues(key, first.get(key), second.get(key))).toList(), false);
        }
        if (first.isArray() && second.isArray()) {
            return compareLists(name, first, second);
        }
        return new Difference(name, isSame(first, second) ? Difference.Kind.SAME : Difference.Kind.CHANGED, first, second, List.of(), false);
    }

    /**
     * A value which only one answer has, with what is in it.
     */
    private Difference createSingle(String name, JsonNode first, JsonNode second) {
        final var children = JsonLocation.root(first == null ? second : first).children().stream()
            .map(child -> createSingle(child.label(), first == null ? null : child.getNode(), first == null ? child.getNode() : null))
            .toList();
        return new Difference(name, first == null ? Difference.Kind.ONLY_SECOND : Difference.Kind.ONLY_FIRST, first, second, children, false);
    }

    private static Difference createContainer(String name, JsonNode first, JsonNode second, List<Difference> children, boolean reordered) {
        final var same = !reordered && children.stream().allMatch(child -> child.kind() == Difference.Kind.SAME);
        return new Difference(name, same ? Difference.Kind.SAME : Difference.Kind.INSIDE, first, second, children, reordered);
    }

    private static boolean isSame(JsonNode first, JsonNode second) {
        return first.isNumber() && second.isNumber() ? first.decimalValue().compareTo(second.decimalValue()) == 0 : first.equals(second);
    }

    private Difference compareLists(String name, JsonNode first, JsonNode second) {
        if (matching.mode() != ListMatching.Mode.POSITION) {
            final var identifier = findIdentifier(first, second);
            if (identifier.isPresent()) {
                return compareByIdentifier(name, first, second, identifier.get());
            }
            if ((long) first.size() * second.size() <= MAX_ALIGNMENT) {
                return createContainer(name, first, second, align(first, second), false);
            }
        }
        final var children = new ArrayList<Difference>();
        for (int i = 0; i < Math.max(first.size(), second.size()); i++) {
            children.add(compareValues("[" + i + "]", first.get(i), second.get(i)));
        }
        return createContainer(name, first, second, children, false);
    }

    private Optional<String> findIdentifier(JsonNode first, JsonNode second) {
        if (first.isEmpty() || second.isEmpty()) {
            return Optional.empty();
        }
        // The one chosen by the user counts even when the lists have no item in common
        final var chosen = Stream.of(matching.property()).filter(name -> !name.isEmpty() && identifies(first, name) && identifies(second, name));
        final var usual = IDENTIFIERS.stream().filter(name -> identifies(first, name) && identifies(second, name)).filter(name -> {
            final var values = index(first, name).keySet();
            return index(second, name).keySet().stream().anyMatch(values::contains);
        });
        return Stream.concat(chosen, usual).findFirst();
    }

    private static boolean identifies(JsonNode list, String name) {
        final var usable = list.values().stream().allMatch(item -> item.path(name).isValueNode() && !item.path(name).isNull());
        return usable && index(list, name).size() == list.size();
    }

    private static Map<String, JsonNode> index(JsonNode list, String name) {
        final var items = new LinkedHashMap<String, JsonNode>();
        list.values().forEach(item -> items.put(item.path(name).asString(""), item));
        return items;
    }

    private Difference compareByIdentifier(String name, JsonNode first, JsonNode second, String identifier) {
        final var firstItems = index(first, identifier);
        final var secondItems = index(second, identifier);
        final var keys = new LinkedHashSet<>(firstItems.keySet());
        keys.addAll(secondItems.keySet());
        final var children = keys.stream()
            .map(key -> compareValues("[" + identifier + "=" + key + "]", firstItems.get(key), secondItems.get(key)))
            .toList();
        final var firstOrder = firstItems.keySet().stream().filter(secondItems::containsKey).toList();
        final var secondOrder = secondItems.keySet().stream().filter(firstItems::containsKey).toList();
        return createContainer(name, first, second, children, !firstOrder.equals(secondOrder));
    }

    /**
     * Keeps the items which are the same next to each other, so that a new item does not make all those after it look
     * changed. What is left between them is compared in its order.
     */
    private List<Difference> align(JsonNode first, JsonNode second) {
        final var numbers = new HashMap<JsonNode, Integer>();
        final var firstNumbers = first.values().stream().mapToInt(item -> numbers.computeIfAbsent(item, _ -> numbers.size())).toArray();
        final var secondNumbers = second.values().stream().mapToInt(item -> numbers.computeIfAbsent(item, _ -> numbers.size())).toArray();
        final var common = findCommonLengths(firstNumbers, secondNumbers);

        final var children = new ArrayList<Difference>();
        int firstIndex = 0;
        int secondIndex = 0;
        int firstStart = 0;
        int secondStart = 0;
        while (firstIndex < firstNumbers.length && secondIndex < secondNumbers.length) {
            if (firstNumbers[firstIndex] == secondNumbers[secondIndex]) {
                addPairs(children, first, firstStart, firstIndex, second, secondStart, secondIndex);
                children.add(compareValues("[" + firstIndex + "]", first.get(firstIndex), second.get(secondIndex)));
                firstIndex++;
                secondIndex++;
                firstStart = firstIndex;
                secondStart = secondIndex;
            } else if (common[firstIndex + 1][secondIndex] >= common[firstIndex][secondIndex + 1]) {
                firstIndex++;
            } else {
                secondIndex++;
            }
        }
        addPairs(children, first, firstStart, first.size(), second, secondStart, second.size());
        return children;
    }

    private void addPairs(List<Difference> children, JsonNode first, int firstStart, int firstEnd, JsonNode second, int secondStart, int secondEnd) {
        for (int i = 0; i < Math.max(firstEnd - firstStart, secondEnd - secondStart); i++) {
            final var inFirst = firstStart + i < firstEnd;
            final var inSecond = secondStart + i < secondEnd;
            children.add(compareValues("[" + (inFirst ? firstStart + i : secondStart + i) + "]",
                inFirst ? first.get(firstStart + i) : null, inSecond ? second.get(secondStart + i) : null));
        }
    }

    /**
     * For each pair of positions, the length of the longest sequence which the two lists have in common from there on.
     */
    private static int[][] findCommonLengths(int[] first, int[] second) {
        final var lengths = new int[first.length + 1][second.length + 1];
        for (int i = first.length - 1; i >= 0; i--) {
            checkInterrupt();
            for (int j = second.length - 1; j >= 0; j--) {
                lengths[i][j] = first[i] == second[j] ? lengths[i + 1][j + 1] + 1 : Math.max(lengths[i + 1][j], lengths[i][j + 1]);
            }
        }
        return lengths;
    }

    /**
     * Stops a comparison which nobody waits for, because the user has changed what is compared.
     */
    private static void checkInterrupt() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }

    private static JsonNode strip(JsonNode node, Set<String> names) {
        if (names.isEmpty() || !node.isContainer()) {
            return node;
        }
        checkInterrupt();
        if (node.isArray()) {
            final var array = JsonNodeFactory.instance.arrayNode();
            node.values().forEach(value -> array.add(strip(value, names)));
            return array;
        }
        final var object = JsonNodeFactory.instance.objectNode();
        node.properties().stream().filter(property -> !names.contains(property.getKey().toLowerCase(Locale.ROOT)))
            .forEach(property -> object.set(property.getKey(), strip(property.getValue(), names)));
        return object;
    }

    private static void collectIdentifiers(JsonNode node, Set<String> names) {
        if (node.isArray()) {
            node.values().stream().flatMap(item -> item.properties().stream()).filter(property -> property.getValue().isValueNode())
                .forEach(property -> names.add(property.getKey()));
        }
        node.values().stream().filter(JsonNode::isContainer).forEach(value -> collectIdentifiers(value, names));
    }

    /**
     * What is in two values which are the same. Usually most of an answer is the same, so it is read only when it is opened.
     */
    private final class SameChildren extends AbstractList<Difference> {

        private final String name;
        private final JsonNode first;
        private final JsonNode second;

        private SameChildren(String name, JsonNode first, JsonNode second) {
            this.name = name;
            this.first = first;
            this.second = second;
        }

        @Override
        public int size() {
            return first.size();
        }

        @Override
        public Difference get(int index) {
            return read().get(index);
        }

        @Override
        public Iterator<Difference> iterator() {
            return read().iterator();
        }

        private List<Difference> read() {
            return compareInside(name, first, second).children();
        }

    }

}
