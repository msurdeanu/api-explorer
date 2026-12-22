package org.apiexplorer.view;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;

/**
 * Asks which document to add to the workspace.
 */
final class AddApiDialog extends Dialog<AddApiDialog.Request> {

    private final TextField address = new TextField();
    private final TextField name = new TextField();

    AddApiDialog(Window owner, String proposedAddress) {
        initOwner(owner);
        setTitle("Add an API");
        setHeaderText("The address of a Swagger / OpenAPI document, or of its Swagger UI page.");
        address.setText(proposedAddress);
        address.setPromptText("https://test.company.com/v3/api-docs");
        HBox.setHgrow(address, Priority.ALWAYS);
        name.setPromptText("The title of the document");
        final var file = new Button("File…");
        file.setMinWidth(Region.USE_PREF_SIZE);
        file.setOnAction(_ -> {
            final var chosen = chooseFile(getDialogPane().getScene().getWindow());
            if (chosen != null) {
                address.setText(chosen.getPath());
            }
        });
        final var content = new VBox(6, Nodes.label("Address or file", "parameter-name"), new HBox(8, address, file),
            Nodes.wrapped("A file is copied in the workspace, so that the others have it too.", "hint", "small"),
            Nodes.label("Name", "parameter-name"), name);
        content.setPrefWidth(620);
        getDialogPane().setContent(content);
        getDialogPane().setMaxWidth(Double.MAX_VALUE);
        final var add = new ButtonType("Add", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(add, ButtonType.CANCEL);
        getDialogPane().lookupButton(add).disableProperty().bind(address.textProperty().map(String::isBlank));
        setResultConverter(button -> add.equals(button) ? new Request(address.getText(), name.getText()) : null);
        Platform.runLater(address::requestFocus);
    }

    /**
     * Asks for the file of a document, and returns null when the user gives up.
     */
    static File chooseFile(Window owner) {
        final var chooser = new FileChooser();
        chooser.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("Swagger / OpenAPI", "*.json", "*.yaml", "*.yml"),
            new FileChooser.ExtensionFilter("All files", "*.*"));
        return chooser.showOpenDialog(owner);
    }

    /**
     * What to add.
     *
     * @param name may be blank
     */
    record Request(String address, String name) {
    }

}
