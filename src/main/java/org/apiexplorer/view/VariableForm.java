package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * The variables of an environment, each on its own row.
 */
final class VariableForm extends ScrollPane {

    private final List<Row> rows = new ArrayList<>();
    private final VBox box = new VBox(6);
    private final Hyperlink add = new Hyperlink("Add a variable");
    private final Runnable onChanged;

    VariableForm(Runnable onChanged) {
        this.onChanged = onChanged;
        add.setOnAction(_ -> {
            final var row = new Row(new Variable("", "", false));
            rows.add(row);
            arrange();
            row.name.requestFocus();
            layout();
            setVvalue(1);
        });
        setContent(box);
        setFitToWidth(true);
        setPrefHeight(190);
        setMinHeight(120);
    }

    void show(List<Variable> variables) {
        rows.clear();
        variables.forEach(variable -> rows.add(new Row(variable)));
        arrange();
    }

    /**
     * What was entered, without the rows which are still empty.
     */
    List<Variable> read() {
        return rows.stream().map(Row::read).filter(variable -> !variable.name().isEmpty() || !variable.value().isEmpty()).toList();
    }

    private void arrange() {
        box.getChildren().setAll(rows);
        box.getChildren().add(add);
    }

    /**
     * A variable as it was entered.
     *
     * @param secret whether its value stays on this computer
     */
    record Variable(String name, String value, boolean secret) {
    }

    private final class Row extends HBox {

        private final TextField name = new TextField();
        private final CheckBox secret = new CheckBox("Secret");
        private TextInputControl value;

        private Row(Variable variable) {
            super(8);
            name.setText(variable.name());
            name.setPromptText("Name");
            name.setPrefWidth(150);
            name.setMinWidth(150);
            name.textProperty().addListener((_, _, _) -> onChanged.run());
            secret.setSelected(variable.secret());
            secret.setMinWidth(USE_PREF_SIZE);
            secret.setTooltip(new Tooltip("The name is saved in the workspace, but the value stays on this computer"));
            secret.selectedProperty().addListener((_, _, _) -> {
                showValue(value.getText());
                onChanged.run();
            });
            final var remove = new Button("✕");
            remove.getStyleClass().addAll(Styles.FLAT, Styles.SMALL);
            remove.setTooltip(new Tooltip("Remove"));
            remove.setMinWidth(USE_PREF_SIZE);
            remove.setOnAction(_ -> {
                rows.remove(this);
                arrange();
                onChanged.run();
            });
            setAlignment(Pos.CENTER_LEFT);
            getChildren().addAll(name, new TextField(), secret, remove);
            showValue(variable.value());
        }

        private Variable read() {
            return new Variable(name.getText().strip(), value.getText().strip(), secret.isSelected());
        }

        /**
         * A secret is not shown, so it needs another kind of field.
         */
        private void showValue(String text) {
            value = secret.isSelected() ? new PasswordField() : new TextField();
            value.setPromptText(secret.isSelected() ? "Not entered on this computer" : "Value");
            value.setText(text);
            value.textProperty().addListener((_, _, _) -> onChanged.run());
            HBox.setHgrow(value, Priority.ALWAYS);
            getChildren().set(1, value);
        }

    }

}
