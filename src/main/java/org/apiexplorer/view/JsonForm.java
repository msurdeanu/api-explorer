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

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The fields of a JSON body: a row for each simple value, and a box which opens for each object and list.
 */
final class JsonForm extends ScrollPane {

    /** The boxes further inside open only on demand, unless there is something in them. */
    private static final int OPEN_DEPTH = 1;
    /** With more fields than this, what is typed is shown late, so the other boxes stay closed until the user opens them. */
    private static final int MAX_OPEN_FIELDS = 150;

    private final Runnable onChanged;
    /** How many fields may still be made without being asked for. */
    private int left = MAX_OPEN_FIELDS;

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
                left = MAX_OPEN_FIELDS;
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
                left = MAX_OPEN_FIELDS;
                fillObject(box, object, depth);
            }));
        }
    }

    private void fillList(VBox box, FormList list, int depth) {
        box.getChildren().setAll(createItems(box, list, 0, list.items().size(), depth));
        box.getChildren().add(createLink("Add an item", () -> {
            list.add();
            final var last = list.items().size() - 1;
            box.getChildren().add(box.getChildren().size() - 1, createItem(box, list, list.items().getLast(), last, depth));
            onChanged.run();
            focusLast(box);
        }));
    }

    /**
     * Makes the items of a part of a list. When there are too many fields, the others are made on demand.
     */
    private List<Node> createItems(VBox box, FormList list, int start, int end, int depth) {
        final var items = list.items();
        final var created = new ArrayList<Node>();
        for (int i = start; i < end && (i == start || left > 0); i++) {
            created.add(createItem(box, list, items.get(i), i, depth));
        }
        final var next = start + created.size();
        if (next < end) {
            final var more = new Hyperlink("Show " + (end - next) + (end - next == 1 ? " more item" : " more items"));
            more.setOnAction(_ -> {
                left = MAX_OPEN_FIELDS;
                final var place = box.getChildren().indexOf(more);
                box.getChildren().remove(place);
                box.getChildren().addAll(place, createItems(box, list, next, end, depth));
            });
            created.add(more);
        }
        return created;
    }

    private Node createItem(VBox box, FormList list, FormValue item, int index, int depth) {
        final var copy = createButton("Copy", "Adds another item like this one", () -> {
            list.copy(item);
            left = MAX_OPEN_FIELDS;
            fillList(box, list, depth);
            onChanged.run();
        });
        final var remove = createButton("✕", "Remove", () -> {
            list.remove(item);
            left = MAX_OPEN_FIELDS;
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
        final var open = left > 0 && (depth < OPEN_DEPTH || isFilled(property.getValue()));
        if (open) {
            fill(content, property.getValue(), depth + 1);
        }
        pane.setExpanded(open);
        pane.expandedProperty().addListener((_, _, expanded) -> {
            if (expanded && content.getChildren().isEmpty()) {
                left = MAX_OPEN_FIELDS;
                fill(content, property.getValue(), depth + 1);
            }
        });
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
        left--;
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
        left--;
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
