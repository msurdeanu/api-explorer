package org.apiexplorer.view;

import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.service.WorkspaceService;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Asks for the name and the folder of a new workspace.
 */
final class NewWorkspaceDialog extends Dialog<NewWorkspaceDialog.Request> {

    private final WorkspaceService workspaceService;
    private final TextField name = new TextField();
    private final TextField folder = new TextField();
    private final Label problem = Nodes.wrapped("", "failure");
    /** The folder follows the name until the user chooses another one. */
    private String proposed = "";

    NewWorkspaceDialog(Window owner, WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
        initOwner(owner);
        setTitle("New workspace");
        setHeaderText("A workspace is a folder with APIs and their environments, which you can share with others.");
        name.setPromptText("Team APIs");
        name.textProperty().addListener((_, _, text) -> {
            if (folder.getText().equals(proposed)) {
                proposed = text.isBlank() ? "" : workspaceService.proposeDirectory(text).toString();
                folder.setText(proposed);
            }
        });
        HBox.setHgrow(folder, Priority.ALWAYS);
        final var choose = new Button("Choose…");
        choose.setMinWidth(Region.USE_PREF_SIZE);
        choose.setOnAction(_ -> {
            final var chosen = new DirectoryChooser().showDialog(getDialogPane().getScene().getWindow());
            if (chosen != null) {
                folder.setText(chosen.getPath());
            }
        });
        problem.setMinHeight(Region.USE_PREF_SIZE);
        final var content = new VBox(6, Nodes.label("Name", "parameter-name"), name, Nodes.label("Folder", "parameter-name"), new HBox(8, folder, choose),
            Nodes.wrapped("It may be the folder of a Git repository. The other files in it are left alone.", "hint", "small"), problem);
        content.setPrefWidth(620);
        getDialogPane().setContent(content);
        getDialogPane().setMaxWidth(Double.MAX_VALUE);
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        getDialogPane().lookupButton(ButtonType.OK).addEventFilter(ActionEvent.ACTION, event -> {
            if (!check()) {
                event.consume();
            }
        });
        setResultConverter(button -> ButtonType.OK.equals(button) ? new Request(name.getText().strip(), Path.of(folder.getText().strip())) : null);
        Platform.runLater(name::requestFocus);
    }

    private boolean check() {
        try {
            if (name.getText().isBlank()) {
                throw new ApiException("Enter a name.");
            }
            workspaceService.checkNew(Path.of(folder.getText().strip()));
            return true;
        } catch (ApiException exception) {
            problem.setText(exception.getMessage());
        } catch (InvalidPathException exception) {
            problem.setText("This is not a valid path: " + exception.getReason());
        }
        return false;
    }

    /**
     * What to make.
     */
    record Request(String name, Path directory) {
    }

}
