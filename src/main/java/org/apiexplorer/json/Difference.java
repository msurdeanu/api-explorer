package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Locale;

/**
 * Two values side by side, and what is different between them.
 *
 * @param name      the name shown to the user, such as {@code city}, {@code [2]} or {@code [id=7]}
 * @param first     null when only the second answer has the value
 * @param second    null when only the first answer has the value
 * @param reordered whether the items which are in both lists are not in the same order
 */
public record Difference(String name, Kind kind, JsonNode first, JsonNode second, List<Difference> children, boolean reordered) {

    public enum Kind {
        SAME,
        /** Two objects or two lists with something different in them. */
        INSIDE,
        CHANGED,
        ONLY_FIRST,
        ONLY_SECOND
    }

    /**
     * How many differences of a kind there are. An object which only one answer has is a single one.
     */
    public int count(Kind counted) {
        if (kind == counted) {
            return 1;
        }
        return kind == Kind.INSIDE ? children.stream().mapToInt(child -> child.count(counted)).sum() : 0;
    }

    public int countReordered() {
        return kind == Kind.SAME ? 0 : (reordered ? 1 : 0) + children.stream().mapToInt(Difference::countReordered).sum();
    }

    /**
     * Whether a text is in the name or in one of the values.
     */
    public boolean matches(String text) {
        return text.isEmpty() || contains(name, text) || first != null && contains(Json.preview(first), text)
            || second != null && contains(Json.preview(second), text);
    }

    public boolean matchesInside(String text) {
        return matches(text) || children.stream().anyMatch(child -> child.matchesInside(text));
    }

    /**
     * Only the rows to show. What is inside a row found by its own text stays whole.
     *
     * @param onlyDifferences whether to leave out what is the same
     * @param text            what the rows must have in them, or an empty text
     */
    public Difference filter(boolean onlyDifferences, String text) {
        if (!onlyDifferences && text.isEmpty()) {
            return this;
        }
        final var left = children.stream()
            .filter(child -> !onlyDifferences || child.kind != Kind.SAME)
            .filter(child -> text.isEmpty() || child.matchesInside(text))
            .map(child -> child.filter(onlyDifferences, child.children.stream().anyMatch(part -> part.matchesInside(text)) ? text : ""))
            .toList();
        return new Difference(name, kind, first, second, left, reordered);
    }

    private static boolean contains(String value, String text) {
        return JsonSearch.contains(value, text.toLowerCase(Locale.ROOT));
    }

}
