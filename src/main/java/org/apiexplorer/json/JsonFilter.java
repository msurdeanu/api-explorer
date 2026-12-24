package org.apiexplorer.json;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;

/**
 * Conditions on the columns of a table, such as {@code status = FAILED, total > 100}. A row must meet all of them.
 */
public final class JsonFilter {

    /** Hides nothing. */
    public static final JsonFilter NONE = new JsonFilter(List.of(), "");

    /** A quote inside the quotes is written twice. */
    private static final String QUOTED = "\"[^\"]*+(?:\"\"[^\"]*+)*+\"";
    private static final Pattern CONDITION = Pattern.compile("\\s*(" + QUOTED + "|[^\"=!<>~,]+)\\s*(!=|>=|<=|==?|>|<|~)\\s*("
        + QUOTED + "(?=\\s*(?:,|\\z))|[^,]*)\\s*(?:,|\\z)");
    private static final Pattern NUMBER = Pattern.compile("[+-]?\\d+(\\.\\d+)?([eE][+-]?\\d{1,4})?");
    private static final Pattern SIMPLE_NAME = Pattern.compile("[^\"=!<>~,\\s]+(\\s+[^\"=!<>~,\\s]+)*");
    private static final Pattern SIMPLE_VALUE = Pattern.compile("[^\"=,\\s][^,]*(?<!\\s)");

    private final List<Condition> conditions;
    private final String problem;

    private JsonFilter(List<Condition> conditions, String problem) {
        this.conditions = List.copyOf(conditions);
        this.problem = problem;
    }

    /**
     * Reads the conditions. One with a mistake is left out, and the others still count.
     *
     * @param records what the table shows, which says what columns there are
     */
    public static JsonFilter of(String text, JsonRecords records) {
        if (text.isBlank() || records.rows().isEmpty()) {
            return NONE;
        }
        final var parser = new Parser(records);
        parser.read(text);
        return new JsonFilter(parser.conditions, parser.problem);
    }

    /**
     * A condition as the user would write it.
     *
     * @param column the names from the record to the value, separated by dots
     */
    public static String write(String column, boolean equal, String value) {
        return writeStart(column) + (equal ? "= " : "!= ") + (SIMPLE_VALUE.matcher(value).matches() ? value : quote(value));
    }

    /**
     * The beginning of a condition, before its operator.
     */
    public static String writeStart(String column) {
        return (SIMPLE_NAME.matcher(column).matches() ? column : quote(column)) + " ";
    }

    public boolean isActive() {
        return !conditions.isEmpty();
    }

    /**
     * The first mistake in the text, or an empty text.
     */
    public String problem() {
        return problem;
    }

    public List<JsonLocation> filterRows(List<JsonLocation> rows) {
        return isActive() ? rows.stream().filter(this::matches).toList() : rows;
    }

    private boolean matches(JsonLocation row) {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
        final var node = row.getNode();
        return conditions.stream().allMatch(condition -> condition.matches(node));
    }

    private static String quote(String text) {
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    /**
     * Whether there is no value in it, at any depth.
     */
    static boolean isEmpty(JsonNode node) {
        if (node.isContainer()) {
            return node.values().stream().allMatch(JsonFilter::isEmpty);
        }
        return node.isNull() || node.asString("").isEmpty();
    }

    /**
     * The number in a text, or null when it is not one.
     */
    static BigDecimal readNumber(String text) {
        return NUMBER.matcher(text).matches() ? new BigDecimal(text) : null;
    }

    @RequiredArgsConstructor
    private static final class Parser {

        private final JsonRecords records;
        private final List<Condition> conditions = new ArrayList<>();
        private String problem = "";

        private void read(String text) {
            final var matcher = CONDITION.matcher(text);
            var position = 0;
            while (position < text.length()) {
                if (matcher.region(position, text.length()).lookingAt()) {
                    add(matcher.group(1).strip(), matcher.group(2), matcher.group(3).strip());
                    position = matcher.end();
                } else {
                    final var comma = text.indexOf(',', position);
                    final var end = comma < 0 ? text.length() : comma;
                    if (!text.substring(position, end).isBlank()) {
                        report("A condition must look like status = FAILED, but this one does not: " + text.substring(position, end).strip());
                    }
                    position = end + 1;
                }
            }
        }

        private void add(String name, String symbol, String value) {
            final var operator = Operator.of(symbol);
            final var path = findPath(unquote(name));
            if (path.isEmpty()) {
                report("There is no column " + unquote(name));
            } else if (value.isEmpty() || value.equals(quote("")) && !operator.isEquality()) {
                report("A value is missing after " + name + " " + symbol + (operator.isEquality() ? " (\"\" finds what is empty)" : ""));
            } else if (value.startsWith("\"") && !value.matches(QUOTED)) {
                report("The value must end with a quote: " + value);
            } else {
                final var searched = unquote(value).toLowerCase(Locale.ROOT);
                conditions.add(new Condition(path.get(), operator, searched, readNumber(searched)));
            }
        }

        private void report(String found) {
            problem = problem.isEmpty() ? found : problem;
        }

        /**
         * The path from a row to a column. The rows which are not objects have a column of their own, whose path is empty.
         */
        private Optional<String> findPath(String name) {
            if (isColumn(records.columns(), name)) {
                return Optional.of(name);
            }
            return records.mixed() && JsonRecords.VALUE_COLUMN.equalsIgnoreCase(name) ? Optional.of("") : Optional.empty();
        }

        /**
         * Whether it is the name of a column, or of something inside the values of a column.
         */
        private static boolean isColumn(List<JsonColumn> columns, String name) {
            return columns.stream().anyMatch(column -> {
                final var start = column.name() + ".";
                return column.name().equalsIgnoreCase(name) || name.length() > start.length() && name.regionMatches(true, 0, start, 0, start.length())
                    && (column.children().isEmpty() || isColumn(column.children(), name.substring(start.length())));
            });
        }

        private static String unquote(String text) {
            return text.startsWith("\"") && text.length() > 1 ? text.substring(1, text.length() - 1).replace("\"\"", "\"") : text;
        }

    }

    /**
     * What a row must have.
     *
     * @param path   the names of the properties from the row to the value, separated by dots, or an empty text for the row itself
     * @param value  in small letters. An empty one stands for all the ways to have no value
     * @param number the value as a number, or null when it is not one
     */
    private record Condition(String path, Operator operator, String value, BigDecimal number) {

        private boolean matches(JsonNode row) {
            final var found = (!path.isEmpty() || !row.isObject()) && isIn(row, path);
            return switch (operator) {
                case EQUAL -> found != value.isEmpty();
                case NOT_EQUAL -> found == value.isEmpty();
                default -> found;
            };
        }

        /**
         * Whether it is true for one of the values. A list has as many as its items.
         *
         * @param rest the path from here on
         */
        private boolean isIn(JsonNode node, String rest) {
            if (node.isArray() || rest.isEmpty() && node.isObject()) {
                return node.values().stream().anyMatch(inside -> isIn(inside, rest));
            }
            if (rest.isEmpty()) {
                return isTrueFor(node);
            }
            final var child = find(node, rest);
            if (child != null) {
                return isIn(child, "");
            }
            // The names may have dots in them too
            for (int dot = rest.indexOf('.'); dot > 0; dot = rest.indexOf('.', dot + 1)) {
                final var inside = find(node, rest.substring(0, dot));
                if (inside != null && isIn(inside, rest.substring(dot + 1))) {
                    return true;
                }
            }
            return false;
        }

        private static JsonNode find(JsonNode node, String name) {
            final var exact = node.get(name);
            if (exact != null || !node.isObject()) {
                return exact;
            }
            for (final var property : node.properties()) {
                if (property.getKey().equalsIgnoreCase(name)) {
                    return property.getValue();
                }
            }
            return null;
        }

        private boolean isTrueFor(JsonNode node) {
            if (value.isEmpty()) {
                return !isEmpty(node);
            }
            if (operator == Operator.CONTAINS) {
                return JsonSearch.contains(Json.preview(node), value);
            }
            if (operator.isEquality()) {
                return Json.preview(node).equalsIgnoreCase(value) || number != null && node.isNumber() && node.decimalValue().compareTo(number) == 0;
            }
            return isInOrder(node);
        }

        private boolean isInOrder(JsonNode node) {
            if (number == null) {
                // Such as the dates, which are in the order of their letters
                return node.isString() && operator.order.test(String.CASE_INSENSITIVE_ORDER.compare(node.asString(), value));
            }
            // An amount is often sent as a text
            final var other = node.isNumber() ? node.decimalValue() : node.isString() ? readNumber(node.asString()) : null;
            return other != null && operator.order.test(other.compareTo(number));
        }

    }

    @RequiredArgsConstructor
    private enum Operator {

        EQUAL("=", result -> result == 0),
        NOT_EQUAL("!=", result -> result == 0),
        GREATER_OR_EQUAL(">=", result -> result >= 0),
        GREATER(">", result -> result > 0),
        LESS_OR_EQUAL("<=", result -> result <= 0),
        LESS("<", result -> result < 0),
        CONTAINS("~", _ -> false);

        private final String symbol;
        private final IntPredicate order;

        private static Operator of(String symbol) {
            return Arrays.stream(values()).filter(operator -> operator.symbol.equals(symbol)).findFirst().orElse(EQUAL);
        }

        private boolean isEquality() {
            return this == EQUAL || this == NOT_EQUAL;
        }

    }

}
