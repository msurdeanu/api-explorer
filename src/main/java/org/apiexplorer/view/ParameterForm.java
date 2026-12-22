package org.apiexplorer.view;

import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.apiexplorer.openapi.Parameter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A form made from parameters, with a row for each of them.
 */
final class ParameterForm extends GridPane {

    private final List<ParameterField> fields;

    ParameterForm(List<Parameter> parameters) {
        fields = parameters.stream().map(ParameterField::new).toList();
        prepare(this);
        for (int i = 0; i < fields.size(); i++) {
            final var parameter = fields.get(i).getParameter();
            add(createName(parameter.name(), parameter.required(), parameter.place().name().toLowerCase(Locale.ROOT) + " · " + parameter.type()), 0, i);
            add(createValue(fields.get(i).getNode(), parameter.description().strip()), 1, i);
        }
    }

    /**
     * The parameters which have a value.
     */
    Map<Parameter, List<String>> values() {
        final var values = new LinkedHashMap<Parameter, List<String>>();
        for (final var field : fields) {
            if (!field.values().isEmpty()) {
                values.put(field.getParameter(), field.values());
            }
        }
        return values;
    }

    /**
     * An empty form with the same two columns.
     */
    static GridPane createGrid() {
        final var grid = new GridPane();
        prepare(grid);
        return grid;
    }

    static VBox createName(String text, boolean required, String type) {
        final var name = Nodes.label(text + (required ? " *" : ""), "parameter-name");
        name.setTooltip(new Tooltip(text));
        final var box = new VBox(name, Nodes.label(type, "hint", "small"));
        GridPane.setValignment(box, VPos.TOP);
        return box;
    }

    static VBox createValue(Node field, String description) {
        final var box = new VBox(3, field);
        if (!description.isEmpty()) {
            box.getChildren().add(Nodes.wrapped(description, "hint", "small"));
        }
        return box;
    }

    private static void prepare(GridPane grid) {
        grid.getStyleClass().add("parameter-form");
        final var names = new ColumnConstraints();
        names.setMinWidth(130);
        names.setMaxWidth(260);
        final var values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        values.setMinWidth(160);
        grid.getColumnConstraints().addAll(names, values);
    }

}
