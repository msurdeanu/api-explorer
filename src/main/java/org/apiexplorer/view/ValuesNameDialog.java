package org.apiexplorer.view;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;

/**
 * Asks for the name of saved values.
 */
final class ValuesNameDialog extends Dialog<String> {

    private static final double WIDTH = 520;

    private final TextField name = new TextField();

    private ValuesNameDialog(Window owner, String title, String button, String current) {
        initOwner(owner);
        setTitle(title);
        setHeaderText(null);
        name.setText(current);
        name.setPromptText("Test client");
        final var accept = new ButtonType(button, ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(accept, ButtonType.CANCEL);
        getDialogPane().setMaxWidth(Double.MAX_VALUE);
        setResultConverter(chosen -> accept.equals(chosen) ? name.getText().strip() : null);
        Platform.runLater(() -> {
            name.requestFocus();
            name.selectAll();
        });
    }

    /**
     * @param names   those which are in use, whose values would be replaced
     * @param secrets the names of the values which should not be saved
     */
    static ValuesNameDialog forSaving(Window owner, String current, List<String> names, List<String> secrets) {
        final var dialog = new ValuesNameDialog(owner, "Save the values", "Save", current);
        final var taken = new Label();
        taken.getStyleClass().addAll("small", "notice-text");
        taken.textProperty().bind(Bindings.createStringBinding(() -> dialog.isAmong(names) ? "The values which have this name are replaced." : "",
            dialog.name.textProperty()));
        final var content = dialog.createContent(taken);
        if (!secrets.isEmpty()) {
            content.getChildren().add(createText("This looks secret: " + String.join(", ", secrets) + ". Everybody who has the workspace "
                + "would be able to read it. Put it in a variable marked as secret, and write its name in its place, such as {{token}}.", "failure"));
        }
        content.getChildren().add(createText("The parameters, the headers and the body are saved in the workspace, for everybody who has it. "
            + "A chosen file is not. What is not the same in all the environments can be a variable, such as {{customerId}}.", "hint", "small"));
        dialog.acceptButton().disableProperty().bind(Bindings.createBooleanBinding(() -> dialog.name.getText().isBlank(), dialog.name.textProperty()));
        return dialog;
    }

    /**
     * @param others the names which cannot be used
     */
    static ValuesNameDialog forRenaming(Window owner, String current, List<String> others) {
        final var dialog = new ValuesNameDialog(owner, "Rename the values", "Rename", current);
        final var taken = new Label();
        taken.getStyleClass().addAll("small", "failure");
        taken.textProperty().bind(Bindings.createStringBinding(() -> dialog.isAmong(others) ? "Other values already have this name." : "",
            dialog.name.textProperty()));
        dialog.createContent(taken);
        dialog.acceptButton().disableProperty().bind(Bindings.createBooleanBinding(() -> dialog.name.getText().isBlank() || dialog.isAmong(others),
            dialog.name.textProperty()));
        return dialog;
    }

    private VBox createContent(Label taken) {
        final var content = new VBox(8, Nodes.label("Name", "parameter-name"), name, taken);
        content.setPrefWidth(WIDTH);
        getDialogPane().setContent(content);
        return content;
    }

    private Button acceptButton() {
        return (Button) getDialogPane().lookupButton(getDialogPane().getButtonTypes().getFirst());
    }

    private boolean isAmong(List<String> names) {
        return names.stream().anyMatch(other -> other.equalsIgnoreCase(name.getText().strip()));
    }

    private static Label createText(String text, String... styles) {
        final var label = Nodes.wrapped(text, styles);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

}
