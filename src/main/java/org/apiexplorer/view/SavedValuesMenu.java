package org.apiexplorer.view;

import javafx.event.Event;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.RequestValues;
import org.apiexplorer.domain.SavedValues;
import org.apiexplorer.openapi.Operation;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The saved values of an endpoint, to be filled in again in its form. They are files of the workspace, as the environments.
 */
final class SavedValuesMenu extends MenuButton {

    private final ApiSession session;
    private final Operation operation;
    private final WorkspaceBar workspaceBar;
    private final Supplier<RequestValues> form;
    private final Consumer<RequestValues> onFill;
    /** The name of those used last, proposed when they are saved again. */
    private String usedName = "";
    /** What the last ones have replaced in the form, or null. */
    private RequestValues replaced;

    /**
     * @param form   reads what is filled in, or fails when it cannot be a request yet
     * @param onFill fills in the form
     */
    SavedValuesMenu(ApiSession session, Operation operation, WorkspaceBar workspaceBar, Supplier<RequestValues> form, Consumer<RequestValues> onFill) {
        super("Saved values");
        this.session = session;
        this.operation = operation;
        this.workspaceBar = workspaceBar;
        this.form = form;
        this.onFill = onFill;
        getStyleClass().add("saved-values");
        setMinWidth(USE_PREF_SIZE);
        setMaxHeight(USE_PREF_SIZE);
        setTooltip(new Tooltip("Fills in the form with values saved before, such as those of a test client"));
        // Others may have changed since the last time
        addEventHandler(ON_SHOWING, (Event _) -> fillItems());
    }

    /**
     * The saved values of this endpoint, by their names.
     */
    List<SavedValues> find() {
        return session.values().get().stream().filter(saved -> saved.endpoint().equals(operation.key())).toList();
    }

    void fill(SavedValues saved) {
        final var before = read().orElse(null);
        onFill.accept(saved.values());
        usedName = saved.name();
        replaced = saved.values().equals(before) ? null : before;
    }

    /**
     * What is filled in, unless it cannot be a request yet.
     */
    Optional<RequestValues> read() {
        try {
            return Optional.of(form.get());
        } catch (ApiException _) {
            // Something in it is not finished
            return Optional.empty();
        }
    }

    void askAndSave() {
        final RequestValues values;
        try {
            values = form.get();
        } catch (ApiException exception) {
            final var alert = new Alert(Alert.AlertType.ERROR, exception.getMessage());
            alert.initOwner(getScene().getWindow());
            alert.setHeaderText("The values cannot be saved yet");
            alert.showAndWait();
            return;
        }
        final var names = find().stream().map(SavedValues::name).toList();
        ValuesNameDialog.forSaving(getScene().getWindow(), usedName, names, values.findSecrets()).showAndWait().ifPresent(name -> save(name, values));
    }

    /**
     * Saves the values under a name, in place of those which have it.
     */
    void save(String name, RequestValues values) {
        final var id = find().stream().filter(saved -> saved.name().equalsIgnoreCase(name)).findFirst().map(SavedValues::id).orElse("");
        if (workspaceBar.saveValues(session, new SavedValues(id, name, operation.key(), values))) {
            usedName = name;
            replaced = null;
        }
    }

    void rename(SavedValues saved, String name) {
        if (workspaceBar.saveValues(session, saved.withName(name)) && usedName.equals(saved.name())) {
            usedName = name;
        }
    }

    void delete(SavedValues saved) {
        if (workspaceBar.deleteValues(session, saved) && usedName.equals(saved.name())) {
            usedName = "";
        }
    }

    private void askAndRename(SavedValues saved) {
        final var others = find().stream().filter(other -> other != saved).map(SavedValues::name).toList();
        ValuesNameDialog.forRenaming(getScene().getWindow(), saved.name(), others).showAndWait().ifPresent(name -> rename(saved, name));
    }

    private void askAndDelete(SavedValues saved) {
        final var alert = new Alert(Alert.AlertType.CONFIRMATION, "Their file is deleted from the workspace.");
        alert.initOwner(getScene().getWindow());
        alert.setHeaderText("Delete the values " + saved.name() + "?");
        if (alert.showAndWait().filter(ButtonType.OK::equals).isPresent()) {
            delete(saved);
        }
    }

    private void undo() {
        final var before = replaced;
        replaced = null;
        onFill.accept(before);
    }

    private void fillItems() {
        final var all = find();
        final var current = read();
        getItems().setAll(all.stream().map(saved -> {
            final var item = new RadioMenuItem(saved.name());
            // Those which are in the form now, without any change
            item.setSelected(current.filter(saved.values()::equals).isPresent());
            return prepare(item, () -> fill(saved));
        }).toList());
        if (!all.isEmpty()) {
            getItems().add(new SeparatorMenuItem());
        }
        if (replaced != null) {
            getItems().add(prepare(new MenuItem("Put back what was there before"), this::undo));
        }
        getItems().add(prepare(new MenuItem("Save the values…"), this::askAndSave));
        if (!all.isEmpty()) {
            getItems().addAll(createMenu("Rename", all, this::askAndRename), createMenu("Delete", all, this::askAndDelete));
        }
    }

    private static Menu createMenu(String text, List<SavedValues> all, Consumer<SavedValues> action) {
        final var menu = new Menu(text);
        all.forEach(saved -> menu.getItems().add(prepare(new MenuItem(saved.name() + "…"), () -> action.accept(saved))));
        return menu;
    }

    private static MenuItem prepare(MenuItem item, Runnable action) {
        // A name may have an underscore
        item.setMnemonicParsing(false);
        item.setOnAction(_ -> action.run());
        return item;
    }

}
