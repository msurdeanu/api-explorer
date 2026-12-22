package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.apiexplorer.form.BodyForm;
import org.apiexplorer.form.FormJson;
import org.apiexplorer.form.FormList;
import org.apiexplorer.form.FormObject;
import org.apiexplorer.form.FormText;
import org.apiexplorer.form.FormValue;
import org.apiexplorer.openapi.Parameter;
import org.apiexplorer.openapi.Place;
import org.apiexplorer.openapi.ValueKind;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The fields of a JSON body: a row for each simple value, and a box which opens for each object and list.
 */
final class JsonForm extends ScrollPane {

    /** The boxes further inside open only on demand, unless there is something in them. */
    private static final int OPEN_DEPTH = 1;

    private final Runnable onChanged;

    /**
     * Shows a form.
     *
     * @param onChanged called after each change of the user
     */
    JsonForm(BodyForm form, Runnable onChanged) {
        this.onChanged = onChanged;
        final var content = new VBox();
        content.getStyleClass().add("json-form");
        fill(content, form.root(), 0);
        setContent(content);
        setFitToWidth(true);
    }

    private void fill(VBox box, FormValue value, int depth) {
        switch (value) {
            case FormObject object -> fillObject(box, object, depth);
            case FormList list -> fillList(box, list, depth);
            default -> box.getChildren().setAll(createField(value));
        }
    }

    private void fillObject(VBox box, FormObject object, int depth) {
        final var grid = ParameterForm.createGrid();
        var row = 0;
        for (final var property : object.properties()) {
            final var value = property.getValue();
            final var remove = property.isFree() ? createButton("✕", "Remove", () -> {
                object.remove(property);
                fillObject(box, object, depth);
                onChanged.run();
            }) : null;
            if (value instanceof FormObject || value instanceof FormList) {
                final var pane = new HBox(6, createBox(property, depth));
                HBox.setHgrow(pane.getChildren().getFirst(), Priority.ALWAYS);
                addTo(pane, remove);
                grid.add(pane, 0, row, 2, 1);
            } else {
                final var field = new HBox(6, createField(value));
                HBox.setHgrow(field.getChildren().getFirst(), Priority.ALWAYS);
                addTo(field, remove);
                grid.add(property.isFree() ? createNameField(property) : ParameterForm.createName(property.getName(), property.isRequired(),
                    property.getType()), 0, row);
                grid.add(ParameterForm.createValue(field, property.getDescription()), 1, row);
            }
            row++;
        }
        box.getChildren().setAll(grid);
        if (object.isOpen()) {
            box.getChildren().add(createLink("Add a property", () -> {
                object.add();
                fillObject(box, object, depth);
            }));
        }
    }

    private void fillList(VBox box, FormList list, int depth) {
        final var items = list.items();
        box.getChildren().clear();
        for (int i = 0; i < items.size(); i++) {
            box.getChildren().add(createItem(box, list, items.get(i), i, depth));
        }
        box.getChildren().add(createLink("Add an item", () -> {
            list.add();
            fillList(box, list, depth);
            onChanged.run();
            focusLast(box);
        }));
    }

    private Node createItem(VBox box, FormList list, FormValue item, int index, int depth) {
        final var copy = createButton("Copy", "Adds another item like this one", () -> {
            list.copy(item);
            fillList(box, list, depth);
            onChanged.run();
        });
        final var remove = createButton("✕", "Remove", () -> {
            list.remove(item);
            fillList(box, list, depth);
            onChanged.run();
        });
        final var number = Nodes.badge("#" + index, "hint", "small");
        if (!(item instanceof FormObject) && !(item instanceof FormList)) {
            final var field = createField(item);
            HBox.setHgrow(field, Priority.ALWAYS);
            final var row = new HBox(6, number, field, remove);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("form-item");
            return row;
        }
        final var header = new HBox(6, number, Nodes.space(), copy, remove);
        header.setAlignment(Pos.CENTER_LEFT);
        final var content = new VBox();
        fill(content, item, depth + 1);
        final var card = new VBox(header, content);
        card.getStyleClass().add("form-card");
        return card;
    }

    /**
     * An object or a list inside another object. Its fields are made when it is opened, because a schema may contain itself.
     */
    private TitledPane createBox(FormObject.Property property, int depth) {
        final var content = new VBox();
        final var pane = new TitledPane(property.getName() + (property.isRequired() ? " *" : ""), content);
        pane.setGraphic(Nodes.label(property.getType(), "hint", "small"));
        pane.setContentDisplay(ContentDisplay.RIGHT);
        pane.setGraphicTextGap(10);
        pane.setMnemonicParsing(false);
        pane.setAnimated(false);
        pane.getStyleClass().add(Styles.DENSE);
        if (!property.getDescription().isEmpty()) {
            pane.setTooltip(new Tooltip(property.getDescription()));
        }
        pane.expandedProperty().addListener((_, _, open) -> {
            if (open && content.getChildren().isEmpty()) {
                fill(content, property.getValue(), depth + 1);
            }
        });
        // It is expanded at first, and then nothing would be made
        pane.setExpanded(false);
        pane.setExpanded(depth < OPEN_DEPTH || isFilled(property.getValue()));
        return pane;
    }

    private static boolean isFilled(FormValue value) {
        return value instanceof FormObject object ? object.isFilled() : value instanceof FormList list && !list.items().isEmpty();
    }

    private Node createField(FormValue value) {
        return switch (value) {
            case FormText text -> {
                // Several lines do not fit in a simple field
                final var kind = text.getText().contains("\n") ? ValueKind.JSON : ValueKind.SINGLE;
                yield createField(kind, text.getOptions(), text.getHint(), text.getText(), text::setText, text::isWrong);
            }
            case FormJson json -> createField(ValueKind.JSON, List.of(), "JSON", json.getText(), json::setText, json::isWrong);
            default -> throw new IllegalArgumentException("It has a box of its own");
        };
    }

    private Node createField(ValueKind kind, List<String> options, String hint, String current, Consumer<String> setter, BooleanSupplier wrong) {
        final var field = new ParameterField(new Parameter("", Place.FORM, kind, "", false, "", options, "", ""));
        final var input = field.getInput();
        input.setPromptText(hint);
        input.setText(current);
        final Runnable check = () -> field.getNode().pseudoClassStateChanged(Styles.STATE_DANGER, wrong.getAsBoolean());
        check.run();
        input.textProperty().addListener((_, _, entered) -> {
            setter.accept(entered == null ? "" : entered);
            check.run();
            onChanged.run();
        });
        return field.getNode();
    }

    private TextField createNameField(FormObject.Property property) {
        final var name = new TextField(property.getName());
        name.setPromptText("Name");
        name.textProperty().addListener((_, _, entered) -> {
            property.rename(entered);
            onChanged.run();
        });
        return name;
    }

    private static void addTo(HBox row, Button button) {
        if (button != null) {
            row.getChildren().add(button);
        }
    }

    private static Button createButton(String text, String tooltip, Runnable action) {
        final var button = new Button(text);
        button.getStyleClass().addAll(Styles.FLAT, Styles.SMALL);
        button.setTooltip(new Tooltip(tooltip));
        button.setMinWidth(USE_PREF_SIZE);
        button.setOnAction(_ -> action.run());
        return button;
    }

    private static Hyperlink createLink(String text, Runnable action) {
        final var link = new Hyperlink(text);
        link.setOnAction(_ -> action.run());
        return link;
    }

    /**
     * Puts the cursor in the first field of the item which was just added.
     */
    private static void focusLast(VBox box) {
        final var children = box.getChildren();
        if (children.size() > 1) {
            final var input = children.get(children.size() - 2).lookup(".text-input");
            if (input != null) {
                input.requestFocus();
            }
        }
    }

}
