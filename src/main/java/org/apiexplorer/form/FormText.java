package org.apiexplorer.form;

import lombok.Getter;
import org.apiexplorer.http.BodyText;
import org.apiexplorer.json.Json;
import org.apiexplorer.openapi.Schemas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A text, a number or a boolean.
 */
public final class FormText extends FormValue {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d{1,3})?");
    private static final Pattern INTEGER = Pattern.compile("-?(0|[1-9]\\d*)");
    private static final Pattern BOOLEAN = Pattern.compile("true|false");

    private final JsonNode original;
    private final String type;
    /** The values to choose from, or none. */
    @Getter
    private final List<String> options;
    /** What to write there, such as an example, or an empty text. */
    @Getter
    private final String hint;
    @Getter
    private String text;
    private boolean changed;

    FormText(Schemas schemas, JsonNode schema, String type, JsonNode original) {
        this.original = original;
        this.type = type.isEmpty() ? Json.typeName(original) : type;
        final var allowed = schema.path("enum").values().stream().filter(value -> !value.isNull()).map(value -> value.asString("")).toList();
        options = "boolean".equals(this.type) ? List.of("true", "false") : allowed;
        text = original.isNull() ? "" : BodyText.unmark(original.asString(""));
        hint = createHint(schemas.example(schema), schema.path("format").asString(""));
    }

    public void setText(String newText) {
        changed = true;
        text = newText;
    }

    /**
     * Whether the text is not of the type which the schema wants. It is sent all the same, because a test may need it.
     */
    public boolean isWrong() {
        final var pattern = switch (type) {
            case "integer" -> INTEGER;
            case "number" -> NUMBER;
            case "boolean" -> BOOLEAN;
            default -> null;
        };
        return pattern != null && !text.isBlank() && !BodyText.isVariable(text) && !pattern.matcher(text.strip()).matches();
    }

    @Override
    public JsonNode value() {
        if (!changed) {
            return original;
        }
        if (text.isEmpty()) {
            return NOTHING;
        }
        final var simple = text.strip();
        return switch (type) {
            case "integer", "number", "boolean" -> {
                if (BodyText.isVariable(simple)) {
                    yield NODES.stringNode(BodyText.mark(simple));
                }
                yield NUMBER.matcher(simple).matches() && !"boolean".equals(type) ? NODES.numberNode(new BigDecimal(simple))
                    : BOOLEAN.matcher(simple).matches() && "boolean".equals(type) ? NODES.booleanNode("true".equals(simple))
                    : NODES.stringNode(text);
            }
            default -> NODES.stringNode(text);
        };
    }

    private String createHint(JsonNode example, String format) {
        if (original.isNull()) {
            return "null";
        }
        if (original.isString() && text.isEmpty()) {
            return "an empty text";
        }
        if (example.isValueNode() && !example.asString("").isEmpty()) {
            return "e.g. " + example.asString("");
        }
        return switch (format) {
            case "date" -> "e.g. 2026-01-31";
            case "date-time" -> "e.g. 2026-01-31T10:15:30Z";
            default -> "";
        };
    }

}
