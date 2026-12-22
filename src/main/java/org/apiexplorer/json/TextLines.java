package org.apiexplorer.json;

import tools.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.AbstractList;
import java.util.Arrays;
import java.util.Locale;
import java.util.RandomAccess;
import java.util.concurrent.CancellationException;
import java.util.stream.IntStream;

/**
 * The lines of a big text. It is kept as bytes, and a line becomes a text only when it is shown, so hundreds of megabytes
 * can be walked through.
 */
public final class TextLines extends AbstractList<String> implements RandomAccess {

    /** A longer line continues on the next one, because a very long text is drawn slowly. */
    private static final int MAX_LINE = 2000;
    private static final int CHECK_INTERVAL = 1 << 20;

    private final byte[] content;
    private final int length;
    /** Where each line starts, and at the end the length of the text. */
    private final int[] starts;

    private TextLines(byte[] content, int length) {
        this.content = content;
        this.length = length;
        starts = findStarts();
    }

    public static TextLines of(String text) {
        final var bytes = text.getBytes(StandardCharsets.UTF_8);
        return new TextLines(bytes, bytes.length);
    }

    /**
     * A value written with a property on each line.
     *
     * @param expectedSize about how many bytes it has
     */
    public static TextLines of(JsonNode node, int expectedSize) {
        final var buffer = new Buffer(expectedSize);
        Json.writePretty(node, buffer);
        return new TextLines(buffer.content(), buffer.size());
    }

    @Override
    public int size() {
        return starts.length - 1;
    }

    @Override
    public String get(int index) {
        return text(index, index);
    }

    /**
     * The text from a line to another one, both included, as it was before the long lines were cut.
     */
    public String text(int first, int last) {
        var end = starts[last + 1];
        while (end > starts[first] && (content[end - 1] == '\n' || content[end - 1] == '\r')) {
            end--;
        }
        return new String(content, starts[first], end - starts[first], StandardCharsets.UTF_8);
    }

    /**
     * The line of each match, no matter the case. A line with two matches is there twice.
     */
    public int[] search(String text) {
        final var lower = text.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        final var capitals = text.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        // A few letters have another length as capitals, and those are found only as they are written
        final var upper = capitals.length == lower.length ? capitals : lower;
        final var found = IntStream.builder();
        var line = 0;
        var position = 0;
        while (lower.length > 0 && position <= length - lower.length) {
            if (position % CHECK_INTERVAL == 0 && Thread.currentThread().isInterrupted()) {
                throw new CancellationException();
            }
            final var matches = matches(position, lower, upper);
            if (matches) {
                while (starts[line + 1] <= position) {
                    line++;
                }
                found.add(line);
            }
            position += matches ? lower.length : 1;
        }
        return found.build().toArray();
    }

    private boolean matches(int position, byte[] lower, byte[] upper) {
        for (int i = 0; i < lower.length; i++) {
            final var value = content[position + i];
            if (value != lower[i] && value != upper[i]) {
                return false;
            }
        }
        return true;
    }

    private int[] findStarts() {
        var found = new int[1024];
        var count = 1;
        for (int i = 1; i < length; i++) {
            // A letter with several bytes is not cut
            final var tooLong = i - found[count - 1] >= MAX_LINE && (content[i] & 0xC0) != 0x80;
            if (content[i - 1] == '\n' || tooLong) {
                if (count + 1 == found.length) {
                    found = Arrays.copyOf(found, 2 * found.length);
                }
                found[count++] = i;
            }
        }
        found[count++] = length;
        return Arrays.copyOf(found, count);
    }

    /**
     * Gives its bytes without copying them.
     */
    private static final class Buffer extends ByteArrayOutputStream {

        private Buffer(int size) {
            super(size);
        }

        private byte[] content() {
            return buf;
        }

    }

}
