package org.apiexplorer.view;

import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.apiexplorer.openapi.Parameter;
import org.apiexplorer.openapi.ValueKind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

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
            add(createName(parameter.name(), parameter.required(), placeOf(parameter) + " · " + parameter.type()), 0, i);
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
     * Whether a file is chosen in it.
     */
    boolean hasFile() {
        return fields.stream().anyMatch(field -> isFile(field) && !field.values().isEmpty());
    }

    /**
     * What is written in the fields, as it is, by the names of the parameters inside their places. A file is not there, because
     * its path says something only on this computer.
     */
    Map<String, Map<String, String>> texts() {
        final var texts = new LinkedHashMap<String, Map<String, String>>();
        fields.stream().filter(field -> !isFile(field)).forEach(field -> texts.computeIfAbsent(placeOf(field.getParameter()), _ -> new LinkedHashMap<>())
            .put(field.getParameter().name(), Objects.requireNonNullElse(field.getInput().getText(), "")));
        return texts;
    }

    /**
     * Fills in all the fields, and empties those which are not among the texts. A file is never chosen this way, because the
     * texts may come from somebody else, who would receive it.
     */
    void fill(Map<String, Map<String, String>> texts) {
        fields.stream().filter(field -> !isFile(field)).forEach(field -> field.getInput().setText(
            texts.getOrDefault(placeOf(field.getParameter()), Map.of()).getOrDefault(field.getParameter().name(), "")));
    }

    /**
     * Fills in the same as in another form of the same parameters, together with the files.
     */
    void copyFrom(ParameterForm other) {
        for (int i = 0; i < fields.size(); i++) {
            fields.get(i).getInput().setText(other.fields.get(i).getInput().getText());
        }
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

    private static boolean isFile(ParameterField field) {
        final var kind = field.getParameter().kind();
        return kind == ValueKind.FILE || kind == ValueKind.FILE_LIST;
    }

    private static String placeOf(Parameter parameter) {
        return parameter.place().name().toLowerCase(Locale.ROOT);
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
