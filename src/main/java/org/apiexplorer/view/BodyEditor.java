package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.form.BodyForm;
import org.apiexplorer.form.FormJson;
import org.apiexplorer.http.BodyText;
import org.apiexplorer.http.RequestBody;
import org.apiexplorer.openapi.BodyContent;
import org.apiexplorer.openapi.Parameter;
import org.apiexplorer.openapi.Place;
import org.apiexplorer.openapi.SchemaSampler;
import org.apiexplorer.openapi.Schemas;
import org.apiexplorer.openapi.ValueKind;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

import java.nio.file.Path;
import java.util.List;

/**
 * The body of a request. JSON is filled in as a form or as a text, which starts from an example, and what is written in one
 * of them is also in the other. The few endpoints without JSON have the fields of their form, a file, or a plain text.
 */
final class BodyEditor extends BorderPane {

    private final Schemas schemas;
    private final BodyContent content;
    private final TextArea text = new TextArea();
    private final Label problem = Nodes.label("", "small");
    private final ToggleButton formButton = new ToggleButton("Form");
    private final ToggleButton textButton = new ToggleButton("JSON");
    private final Button formatButton = new Button("Format");
    /** The fields of a body which is not JSON, or null. */
    private ParameterForm fields;
    /** The form in place of the text, or null while the text is shown. */
    private BodyForm form;
    /** Whether the form has something which is not in the text yet. */
    private boolean formChanged;

    /**
     * Makes the editor.
     *
     * @param asForm whether JSON is first shown as a form
     */
    BodyEditor(BodyContent content, Schemas schemas, boolean asForm) {
        this.content = content;
        this.schemas = schemas;
        final var bar = new HBox(8, Nodes.label("Body", "parameter-name"));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("body-bar");
        setTop(bar);
        if (content.isForm() || content.isBinary()) {
            fields = new ParameterForm(content.isForm() ? content.fields() : List.of(
                new Parameter("file", Place.FORM, ValueKind.FILE, "binary", true, "", List.of(), "", "")));
            bar.getChildren().add(Nodes.label(content.contentType(), "hint", "small"));
            final var scroll = new ScrollPane(fields);
            scroll.setFitToWidth(true);
            setCenter(scroll);
            return;
        }
        text.getStyleClass().add("code");
        text.setText(createExample());
        setCenter(text);
        if (!content.isJson()) {
            bar.getChildren().add(Nodes.label(content.contentType(), "hint", "small"));
            return;
        }
        text.textProperty().addListener((_, _, _) -> validate());
        fillBar(bar);
        validate();
        if (asForm) {
            showForm(readText());
            if (form.root() instanceof FormJson) {
                // Nothing is known about this body, so there are no fields
                showText();
            }
        }
        select();
    }

    RequestBody body() {
        final var type = content.contentType();
        if (content.isForm()) {
            return new RequestBody.Form(type, fields.values().entrySet().stream()
                .flatMap(entry -> entry.getValue().stream().map(value -> createField(entry.getKey(), value)))
                .toList());
        }
        if (content.isBinary()) {
            return fields.values().values().stream().findFirst()
                .<RequestBody>map(file -> new RequestBody.File(type, Path.of(file.getFirst())))
                .orElse(new RequestBody.None());
        }
        final var current = form != null && formChanged ? form.text() : text.getText();
        return current.isBlank() ? new RequestBody.None() : new RequestBody.Text(type, current);
    }

    /**
     * The fields of a body which is not a text, or null.
     */
    ParameterForm fields() {
        return fields;
    }

    /**
     * The body as a text, or null when it has fields.
     */
    String text() {
        if (fields != null) {
            return null;
        }
        return form != null && formChanged ? form.text() : text.getText();
    }

    /**
     * Puts another text in place of the body, in the view which is shown.
     */
    void fill(String newText) {
        show(newText, form != null);
    }

    /**
     * Fills in the same as in the editor of the same body.
     */
    void copyFrom(BodyEditor other) {
        if (fields != null) {
            fields.copyFrom(other.fields);
            return;
        }
        var copied = other.text.getText();
        try {
            copied = other.text();
        } catch (ApiException _) {
            // Something in the form is not finished, so it is as it was before
        }
        show(copied, other.form != null);
    }

    private void show(String newText, boolean asForm) {
        form = null;
        text.setText(newText);
        if (asForm && (newText.isBlank() || BodyText.parse(newText).isPresent())) {
            showForm(readText());
        } else {
            showText();
        }
        select();
    }

    private void fillBar(HBox bar) {
        final var views = new ToggleGroup();
        formButton.setToggleGroup(views);
        textButton.setToggleGroup(views);
        formButton.getStyleClass().addAll(Styles.SMALL, Styles.LEFT_PILL);
        textButton.getStyleClass().addAll(Styles.SMALL, Styles.RIGHT_PILL);
        formButton.setOnAction(_ -> {
            if (form == null && (text.getText().isBlank() || BodyText.parse(text.getText()).isPresent())) {
                showForm(readText());
            }
            // While the text is wrong it stays, together with what is wrong
            select();
        });
        textButton.setOnAction(_ -> {
            showText();
            select();
        });
        final var example = createButton("Example", "Fills in everything with an example", () -> replace(createExample()));
        final var clear = createButton("Clear", "Leaves everything empty. What is empty is not sent", () -> replace(""));
        formatButton.getStyleClass().add(Styles.SMALL);
        formatButton.setMinWidth(USE_PREF_SIZE);
        formatButton.setOnAction(_ -> BodyText.parse(text.getText()).ifPresent(json -> text.setText(BodyText.write(json))));
        problem.setMinWidth(0);
        bar.getChildren().addAll(new HBox(formButton, textButton), problem, Nodes.space(), example, clear, formatButton);
    }

    /**
     * Puts another body in place of the current one, in the view which is shown.
     */
    private void replace(String newText) {
        text.setText(newText);
        if (form != null) {
            showForm(readText());
            if (newText.isEmpty()) {
                // An empty form still sends an object, if the body is one
                formChanged = true;
            }
        }
    }

    private void showForm(JsonNode value) {
        form = BodyForm.create(schemas, content.schema(), value);
        formChanged = false;
        setCenter(new JsonForm(form, () -> {
            formChanged = true;
            validate();
        }));
        Nodes.show(formatButton, false);
        validate();
    }

    private void showText() {
        if (form != null) {
            try {
                if (formChanged) {
                    text.setText(form.text());
                }
            } catch (ApiException exception) {
                showProblem(exception.getMessage(), true);
                return;
            }
        }
        form = null;
        setCenter(text);
        Nodes.show(formatButton, true);
        validate();
    }

    private void select() {
        formButton.setSelected(form != null);
        textButton.setSelected(form == null);
    }

    private JsonNode readText() {
        return BodyText.parse(text.getText()).orElse(MissingNode.getInstance());
    }

    private void validate() {
        if (form == null) {
            showProblem(text.getText().isBlank() ? "" : BodyText.findError(text.getText()).orElse(""), true);
            return;
        }
        try {
            final var missing = form.missing();
            showProblem(missing.isEmpty() ? "" : "Required: " + String.join(", ", missing), false);
        } catch (ApiException exception) {
            showProblem(exception.getMessage(), true);
        }
    }

    private void showProblem(String message, boolean failure) {
        problem.getStyleClass().setAll("label", "small", failure ? "failure" : "notice-text");
        problem.setText(message);
        problem.setTooltip(message.isEmpty() ? null : new Tooltip(message));
    }

    private String createExample() {
        final var example = content.example().isMissingNode() ? SchemaSampler.sample(schemas, content.schema()) : content.example();
        if (content.isJson()) {
            return example.isMissingNode() ? "" : BodyText.write(example);
        }
        // An example made up as JSON would be wrong in another format
        return example.isString() ? example.asString() : "";
    }

    private static Button createButton(String text, String tooltip, Runnable action) {
        final var button = new Button(text);
        button.getStyleClass().add(Styles.SMALL);
        button.setTooltip(new Tooltip(tooltip));
        button.setMinWidth(USE_PREF_SIZE);
        button.setOnAction(_ -> action.run());
        return button;
    }

    private static RequestBody.Field createField(Parameter parameter, String value) {
        return switch (parameter.kind()) {
            case FILE, FILE_LIST -> new RequestBody.Field(parameter.name(), "", Path.of(value), "");
            case JSON -> new RequestBody.Field(parameter.name(), value, null, "application/json");
            default -> new RequestBody.Field(parameter.name(), value, null, "");
        };
    }

}
