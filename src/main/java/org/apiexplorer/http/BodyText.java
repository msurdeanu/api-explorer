package org.apiexplorer.http;

import org.apiexplorer.json.Json;
import tools.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The text of a JSON body, in which a variable may also stand for a number, as in <code>{"id": {{id}}}</code>. Such a
 * variable is read as a marked text.
 */
public final class BodyText {

    /** Of the characters which are for private use, so it is in no other text. */
    private static final String MARK = String.valueOf((char) 0xE000);
    private static final Pattern MARKED = Pattern.compile("\"" + MARK + "([^\"]*)\"");

    private BodyText() {
    }

    /**
     * The value, or nothing when the text is empty or wrong.
     */
    public static Optional<JsonNode> parse(String text) {
        return Json.parse(markVariables(text));
    }

    /**
     * What is wrong with the text.
     */
    public static Optional<String> findError(String text) {
        return Json.findError(markVariables(text));
    }

    public static String write(JsonNode value) {
        return MARKED.matcher(Json.pretty(value)).replaceAll("$1");
    }

    /**
     * Whether a text is only a variable, so that it may stand for any value.
     */
    public static boolean isVariable(String text) {
        return Variables.PLACEHOLDER.matcher(text.strip()).matches();
    }

    /**
     * A variable which is written without quotes.
     */
    public static String mark(String variable) {
        return MARK + variable.strip();
    }

    public static boolean isMarked(JsonNode value) {
        return value.isString() && value.asString().startsWith(MARK);
    }

    public static String unmark(String text) {
        return text.startsWith(MARK) ? text.substring(1) : text;
    }

    private static String markVariables(String text) {
        final var result = new StringBuilder();
        final var variable = Variables.PLACEHOLDER.matcher(text);
        var quoted = false;
        var position = 0;
        while (position < text.length()) {
            final var character = text.charAt(position);
            if (!quoted && character == '{' && variable.region(position, text.length()).lookingAt()) {
                result.append('"').append(MARK).append(variable.group()).append('"');
                position = variable.end();
                continue;
            }
            // What follows a backslash does not end the text
            final var length = quoted && character == '\\' && position + 1 < text.length() ? 2 : 1;
            quoted = (character == '"') != quoted;
            result.append(text, position, position + length);
            position += length;
        }
        return result.toString();
    }

}
