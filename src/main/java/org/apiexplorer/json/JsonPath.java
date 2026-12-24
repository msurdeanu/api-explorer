package org.apiexplorer.json;

import org.apiexplorer.domain.ApiException;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/**
 * An expression which finds values in an answer, such as {@code $.items[?@.status == 'FAILED'].customer}. It is the
 * JSONPath of RFC 9535.
 */
public final class JsonPath {

    /** A table with more rows takes too much memory, and nobody reads it. */
    private static final int MAX_FOUND = 2_000_000;

    private final List<Segment> segments;

    private JsonPath(List<Segment> segments) {
        this.segments = segments;
    }

    /**
     * Reads an expression, and tells about the first mistake in it.
     */
    public static JsonPath parse(String text) {
        return new JsonPath(new JsonPathParser(text).read());
    }

    /**
     * Whether it leads to a single place, such as {@code $.items[0].customer}.
     */
    public boolean isSingle() {
        return segments.stream().allMatch(segment -> !segment.deep && segment.selectors.size() == 1 && segment.selectors.getFirst().isSingle());
    }

    /**
     * What the expression finds, each with its place in the answer.
     */
    public List<JsonLocation> find(JsonLocation root) {
        final var start = new Found(root, root.getNode());
        final var places = new ArrayList<JsonLocation>();
        follow(segments, start, start, found -> {
            if (places.size() == MAX_FOUND) {
                throw new ApiException("More than two million values are found. Ask for fewer of them.");
            }
            places.add(found.place);
        });
        return places;
    }

    /**
     * @param from where the segments start from
     * @param root the whole answer, for the filters which ask for something else in it
     */
    static List<Found> find(List<Segment> segments, Found from, Found root) {
        final var values = new ArrayList<Found>();
        follow(segments, from, root, values::add);
        return values;
    }

    /**
     * Goes from each value to the end of the expression before the next one, so that a big answer is never whole in memory.
     */
    private static void follow(List<Segment> segments, Found from, Found root, Consumer<Found> onFound) {
        if (segments.isEmpty()) {
            onFound.accept(from);
        } else {
            segments.getFirst().select(from, root, next -> follow(segments.subList(1, segments.size()), next, root, onFound));
        }
    }

    /**
     * A value with its place. The value is kept only while the expression is followed, because one from a big answer is read
     * again each time its place is asked for it.
     */
    record Found(JsonLocation place, JsonNode node) {

        void child(String name, Consumer<Found> next) {
            final var value = node.get(name);
            if (value != null) {
                next.accept(new Found(place.inside(name, 0, value), value));
            }
        }

        void item(int index, Consumer<Found> next) {
            if (node.isArray() && index >= 0 && index < node.size()) {
                final var value = node.get(index);
                next.accept(new Found(place.inside("", index, value), value));
            }
        }

        void children(Consumer<Found> next) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException();
            }
            var index = 0;
            if (node.isArray()) {
                for (final var value : node.values()) {
                    next.accept(new Found(place.inside("", index++, value), value));
                }
            } else {
                for (final var property : node.properties()) {
                    next.accept(new Found(place.inside(property.getKey(), index++, property.getValue()), property.getValue()));
                }
            }
        }

    }

    /**
     * A step of the expression.
     *
     * @param deep      whether to look at any depth, which is written with two dots
     * @param selectors what to take from each value, one after the other
     */
    record Segment(boolean deep, List<Selector> selectors) {

        private void select(Found from, Found root, Consumer<Found> next) {
            selectors.forEach(selector -> selector.select(from, root, next));
            if (deep) {
                from.children(child -> {
                    if (child.node.isContainer()) {
                        select(child, root, next);
                    }
                });
            }
        }

    }

    /**
     * What to take from a value.
     */
    @FunctionalInterface
    interface Selector {

        void select(Found from, Found root, Consumer<Found> next);

        /**
         * Whether it takes at most one value.
         */
        default boolean isSingle() {
            return false;
        }

        static Selector all() {
            return (from, _, next) -> from.children(next);
        }

        /**
         * The items between two of them, without the last one.
         *
         * @param start null for the first one, in the direction of the step
         * @param end   null for all of them
         */
        static Selector slice(Integer start, Integer end, int step) {
            return (from, _, next) -> {
                final var size = from.node.isArray() ? from.node.size() : 0;
                if (step > 0) {
                    final var last = end == null ? size : limit(end, size, 0, size);
                    for (long i = start == null ? 0 : limit(start, size, 0, size); i < last; i += step) {
                        from.item((int) i, next);
                    }
                } else if (step < 0) {
                    final var last = end == null ? -1 : limit(end, size, -1, size - 1);
                    for (long i = start == null ? size - 1 : limit(start, size, -1, size - 1); i > last; i += step) {
                        from.item((int) i, next);
                    }
                }
            };
        }

        static Selector filter(Condition condition) {
            return (from, root, next) -> from.children(child -> {
                if (condition.isTrue(child, root)) {
                    next.accept(child);
                }
            });
        }

        private static int limit(int index, int size, int lowest, int highest) {
            return Math.clamp((long) index + (index < 0 ? size : 0), lowest, Math.max(lowest, highest));
        }

    }

    record Name(String name) implements Selector {

        @Override
        public void select(Found from, Found root, Consumer<Found> next) {
            from.child(name, next);
        }

        @Override
        public boolean isSingle() {
            return true;
        }

    }

    /**
     * @param index a negative one is counted from the end
     */
    record Item(int index) implements Selector {

        @Override
        public void select(Found from, Found root, Consumer<Found> next) {
            from.item(index < 0 ? from.node.size() + index : index, next);
        }

        @Override
        public boolean isSingle() {
            return true;
        }

    }

    /**
     * What a filter asks about a value.
     */
    @FunctionalInterface
    interface Condition {

        boolean isTrue(Found current, Found root);

    }

    /**
     * A side of a comparison: a value which is written in the expression, or those found in the answer, which may be none.
     */
    @FunctionalInterface
    interface Operand {

        List<JsonNode> values(Found current, Found root);

    }

}
