package org.apiexplorer.json;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.json.JsonPath.Condition;
import org.apiexplorer.json.JsonPath.Found;
import org.apiexplorer.json.JsonPath.Item;
import org.apiexplorer.json.JsonPath.Name;
import org.apiexplorer.json.JsonPath.Operand;
import org.apiexplorer.json.JsonPath.Segment;
import org.apiexplorer.json.JsonPath.Selector;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Reads a JSONPath from its beginning to its end.
 */
final class JsonPathParser {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final Pattern PROPERTY = Pattern.compile("[\\p{L}\\p{N}_$-]+");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?([eE][+-]?\\d{1,4})?");
    private static final Pattern INDEX = Pattern.compile("-?\\d{1,9}");
    private static final Pattern WORD = Pattern.compile("[a-z]+");
    private static final Pattern OPERATOR = Pattern.compile("==?|!=|<=|>=|<|>");
    private static final Pattern CODE = Pattern.compile("[0-9a-fA-F]{4}");
    private static final int DEEPEST = 100;
    private static final Map<Character, Character> ESCAPES = Map.of('b', '\b', 'f', '\f', 'n', '\n', 'r', '\r', 't', '\t',
        '\\', '\\', '/', '/', '\'', '\'', '"', '"');
    private static final Map<String, IntPredicate> ORDERS = Map.of("<", order -> order < 0, "<=", order -> order <= 0, ">", order -> order > 0,
        ">=", order -> order >= 0);

    private static final Map<String, JsonNode> WORDS = Map.of("true", NODES.booleanNode(true), "false", NODES.booleanNode(false), "null", NODES.nullNode());
    /** They make a single value from those found, or null when there is none. */
    private static final Map<String, Function<List<JsonNode>, JsonNode>> FUNCTIONS = Map.of(
        "length", values -> values.size() == 1 ? length(values.getFirst()) : null,
        "count", values -> NODES.numberNode(values.size()),
        "value", values -> values.size() == 1 ? values.getFirst() : null);

    private final String text;
    private int position;
    /** How many filters and brackets are open. */
    private int depth;

    JsonPathParser(String text) {
        this.text = text.strip();
    }

    List<Segment> read() {
        if (text.isEmpty()) {
            throw fail("an expression such as $.items[*].id");
        }
        final var segments = new ArrayList<Segment>();
        if (!take("$") && !isNext(".") && !isNext("[")) {
            // The sign of the answer is easy to forget
            segments.add(new Segment(false, List.of(readShortSelector())));
        }
        segments.addAll(readSegments());
        if (position < text.length()) {
            throw fail("a dot or a bracket");
        }
        return segments;
    }

    private List<Segment> readSegments() {
        final var segments = new ArrayList<Segment>();
        while (isNext(".") || isNext("[")) {
            final var deep = take("..");
            if (isNext("[")) {
                segments.add(new Segment(deep, readBrackets()));
            } else {
                if (!deep) {
                    expect(".");
                }
                segments.add(new Segment(deep, List.of(readShortSelector())));
            }
        }
        return segments;
    }

    private Selector readShortSelector() {
        return take("*") ? Selector.all() : new Name(require(PROPERTY, "a name or *"));
    }

    private List<Selector> readBrackets() {
        expect("[");
        final var selectors = new ArrayList<>(List.of(readSelector()));
        while (take(",")) {
            selectors.add(readSelector());
        }
        expect("]");
        return selectors;
    }

    private Selector readSelector() {
        skipSpaces();
        final var selector = readSimpleSelector();
        skipSpaces();
        return selector;
    }

    private Selector readSimpleSelector() {
        if (take("*")) {
            return Selector.all();
        }
        if (take("?")) {
            return Selector.filter(readCondition());
        }
        if (isNext("'") || isNext("\"")) {
            return new Name(readText());
        }
        final var start = readIndex();
        skipSpaces();
        if (!take(":")) {
            if (start == null) {
                throw fail("an index, a name in quotes, * or ?");
            }
            return new Item(start);
        }
        skipSpaces();
        final var end = readIndex();
        skipSpaces();
        final var step = take(":") ? readStep() : null;
        return Selector.slice(start, end, step == null ? 1 : step);
    }

    private Integer readStep() {
        skipSpaces();
        return readIndex();
    }

    private Integer readIndex() {
        final var found = find(INDEX);
        return found == null ? null : Integer.valueOf(found);
    }

    /**
     * Conditions of which one must be true.
     */
    private Condition readCondition() {
        if (++depth > DEEPEST) {
            throw fail("fewer brackets inside each other");
        }
        final var any = new ArrayList<>(List.of(readAll()));
        while (take("||")) {
            any.add(readAll());
        }
        depth--;
        return any.size() == 1 ? any.getFirst() : (current, root) -> any.stream().anyMatch(condition -> condition.isTrue(current, root));
    }

    /**
     * Conditions which must all be true.
     */
    private Condition readAll() {
        final var all = new ArrayList<>(List.of(readSimple()));
        while (take("&&")) {
            all.add(readSimple());
        }
        return all.size() == 1 ? all.getFirst() : (current, root) -> all.stream().allMatch(condition -> condition.isTrue(current, root));
    }

    private Condition readSimple() {
        skipSpaces();
        final var condition = readOne();
        skipSpaces();
        return condition;
    }

    private Condition readOne() {
        if (!isNext("!=") && take("!")) {
            final var condition = readNested();
            return (current, root) -> !condition.isTrue(current, root);
        }
        if (take("(")) {
            final var condition = readCondition();
            expect(")");
            return condition;
        }
        if (isNext("match(") || isNext("search(")) {
            return readMatch();
        }
        return readComparison();
    }

    private Condition readNested() {
        if (++depth > DEEPEST) {
            throw fail("fewer signs after each other");
        }
        final var condition = readSimple();
        depth--;
        return condition;
    }

    /**
     * Whether a text is like a pattern, as a whole or somewhere in it.
     */
    private Condition readMatch() {
        final var whole = take("match(");
        if (!whole) {
            expect("search(");
        }
        final var searched = readOperand();
        expect(",");
        skipSpaces();
        final var start = position;
        final var expression = readText();
        final Pattern pattern;
        try {
            pattern = Pattern.compile(expression);
        } catch (PatternSyntaxException exception) {
            position = start;
            throw fail("a good pattern (" + exception.getDescription() + ")");
        }
        expect(")");
        return (current, root) -> searched.values(current, root).stream().filter(JsonNode::isString).map(value -> pattern.matcher(value.asString()))
            .anyMatch(matcher -> whole ? matcher.matches() : matcher.find());
    }

    private Condition readComparison() {
        final var isQuery = isNext("@") || isNext("$");
        final var first = readOperand();
        final var operator = find(OPERATOR);
        if (operator == null) {
            if (!isQuery) {
                throw fail("a comparison, such as == 5");
            }
            // It only has to be there, even when it is null
            return (current, root) -> !first.values(current, root).isEmpty();
        }
        final var second = readOperand();
        return (current, root) -> compare(first.values(current, root), operator, second.values(current, root));
    }

    private Operand readOperand() {
        skipSpaces();
        final Operand operand;
        if (take("@")) {
            final var segments = readSegments();
            operand = (current, root) -> nodes(JsonPath.find(segments, current, root));
        } else if (take("$")) {
            final var segments = readSegments();
            operand = (_, root) -> nodes(JsonPath.find(segments, root, root));
        } else {
            operand = readValue();
        }
        skipSpaces();
        return operand;
    }

    private Operand readValue() {
        if (isNext("'") || isNext("\"")) {
            return constant(NODES.stringNode(readText()));
        }
        final var number = find(NUMBER);
        if (number != null) {
            return constant(NODES.numberNode(new BigDecimal(number)));
        }
        final var start = position;
        final var found = find(WORD);
        final var word = found == null ? "" : found;
        if (WORDS.containsKey(word)) {
            return constant(WORDS.get(word));
        }
        if (FUNCTIONS.containsKey(word)) {
            return readFunction(FUNCTIONS.get(word));
        }
        final var function = isNext("(");
        position = start;
        throw fail(function ? "one of length(), count(), value(), match() and search()" : "a value such as @.id, 5 or 'text'");
    }

    private Operand readFunction(Function<List<JsonNode>, JsonNode> function) {
        expect("(");
        final var argument = readOperand();
        expect(")");
        return (current, root) -> {
            final var result = function.apply(argument.values(current, root));
            return result == null ? List.of() : List.of(result);
        };
    }

    private static JsonNode length(JsonNode value) {
        if (value.isContainer()) {
            return NODES.numberNode(value.size());
        }
        return value.isString() ? NODES.numberNode(value.asString().codePointCount(0, value.asString().length())) : null;
    }

    private static Operand constant(JsonNode value) {
        final var values = List.of(value);
        return (_, _) -> values;
    }

    private static List<JsonNode> nodes(List<Found> found) {
        return found.stream().map(Found::node).toList();
    }

    /**
     * Whether it is true for some of the values. What is missing is the same only as something else which is missing.
     */
    private static boolean compare(List<JsonNode> first, String operator, List<JsonNode> second) {
        if ("!=".equals(operator)) {
            return !compare(first, "==", second);
        }
        if (first.isEmpty() || second.isEmpty()) {
            return first.isEmpty() && second.isEmpty() && operator.contains("=");
        }
        final var order = ORDERS.get(operator);
        return first.stream().anyMatch(one -> second.stream().anyMatch(other -> order == null ? isSame(one, other) : isInOrder(one, other, order)));
    }

    private static boolean isSame(JsonNode first, JsonNode second) {
        return first.isNumber() && second.isNumber() ? first.decimalValue().compareTo(second.decimalValue()) == 0 : first.equals(second);
    }

    private static boolean isInOrder(JsonNode first, JsonNode second, IntPredicate order) {
        if (first.isNumber() && second.isNumber()) {
            return order.test(first.decimalValue().compareTo(second.decimalValue()));
        }
        if (first.isString() && second.isString()) {
            return order.test(first.asString().compareTo(second.asString()));
        }
        return order.test(0) && isSame(first, second);
    }

    /**
     * A text between quotes of any of the two kinds.
     */
    private String readText() {
        if (!isNext("'") && !isNext("\"")) {
            throw fail("a text in quotes");
        }
        final var start = position;
        final var quote = text.charAt(position++);
        final var result = new StringBuilder();
        while (position < text.length()) {
            final var letter = text.charAt(position++);
            if (letter == quote) {
                return result.toString();
            }
            result.append(letter == '\\' ? readEscaped() : letter);
        }
        position = start;
        throw fail("a quote at the end of the text");
    }

    private char readEscaped() {
        if (take("u")) {
            return (char) Integer.parseInt(require(CODE, "four digits of a character"), 16);
        }
        if (position == text.length()) {
            throw fail("a character after \\");
        }
        final var letter = ESCAPES.get(text.charAt(position));
        if (letter == null) {
            // Else a pattern such as \d would look for something else, without a word
            throw fail("\\\\ for a backslash");
        }
        position++;
        return letter;
    }

    private void skipSpaces() {
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
            position++;
        }
    }

    private boolean isNext(String searched) {
        return text.startsWith(searched, position);
    }

    private boolean take(String searched) {
        final var found = isNext(searched);
        position += found ? searched.length() : 0;
        return found;
    }

    private void expect(String searched) {
        if (!take(searched)) {
            throw fail(searched);
        }
    }

    private String find(Pattern pattern) {
        final var matcher = pattern.matcher(text).region(position, text.length());
        if (!matcher.lookingAt()) {
            return null;
        }
        position = matcher.end();
        return matcher.group();
    }

    private String require(Pattern pattern, String expected) {
        final var found = find(pattern);
        if (found == null) {
            throw fail(expected);
        }
        return found;
    }

    private ApiException fail(String expected) {
        final var rest = text.substring(position);
        return new ApiException("Expected " + expected + (rest.isEmpty() ? " at the end" : " before " + rest));
    }

}
