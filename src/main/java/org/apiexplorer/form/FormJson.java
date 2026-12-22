package org.apiexplorer.form;

import lombok.Getter;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.http.BodyText;
import tools.jackson.databind.JsonNode;

/**
 * A value which has no form, because nothing is known about it or because it is too long. It is written as JSON.
 */
public final class FormJson extends FormValue {

    private final JsonNode original;
    @Getter
    private String text;
    private boolean changed;

    FormJson(JsonNode original) {
        this.original = original;
        text = original.isMissingNode() ? "" : BodyText.write(original);
    }

    public void setText(String newText) {
        changed = true;
        text = newText;
    }

    public boolean isWrong() {
        return !text.isBlank() && BodyText.parse(text).isEmpty();
    }

    @Override
    public JsonNode value() {
        if (!changed) {
            return original;
        }
        if (isWrong()) {
            throw new ApiException("In the form of the body, this is not JSON: " + (text.length() > 60 ? text.substring(0, 60) + "…" : text));
        }
        return BodyText.parse(text).orElse(NOTHING);
    }

}
