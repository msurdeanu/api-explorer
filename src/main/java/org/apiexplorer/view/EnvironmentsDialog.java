package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.event.ActionEvent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.EnvironmentList;
import org.apiexplorer.domain.FileNames;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Changes the environments of an API. Nothing is changed until OK, and OK is refused while something is wrong.
 */
final class EnvironmentsDialog extends Dialog<EnvironmentsDialog.Changed> {

    private final ListView<Draft> list = new ListView<>();
    private final TextField name = new TextField();
    private final TextField server = new TextField();
    private final CheckBox production = new CheckBox("Production: ask before a request which may change data");
    private final VariableForm variables = new VariableForm(this::keep);
    private final Label problem = Nodes.wrapped("", "failure");
    private final Button removeButton = new Button("Remove");
    private final Collection<String> takenIds;
    /** Set while the fields are filled, when a change is not made by the user. */
    private boolean filling;

    /**
     * Makes the dialog.
     *
     * @param secrets  gives the values of the secret variables of an environment
     * @param takenIds what a new environment cannot have as its id
     */
    EnvironmentsDialog(Window owner, EnvironmentList environments, Function<Environment, Map<String, String>> secrets, Collection<String> takenIds) {
        this.takenIds = takenIds;
        initOwner(owner);
        setTitle("Environments");
        setHeaderText("In a request, {{name}} is replaced by the variable with that name of the chosen environment.");
        setResizable(true);

        list.setCellFactory(_ -> new DraftCell());
        list.setPrefSize(190, 330);
        list.getItems().setAll(environments.environments().stream().map(environment -> new Draft(environment, secrets.apply(environment))).toList());
        list.getSelectionModel().selectedItemProperty().addListener((_, _, draft) -> show(draft));
        name.textProperty().addListener((_, _, _) -> keep());
        server.textProperty().addListener((_, _, _) -> keep());
        production.selectedProperty().addListener((_, _, _) -> keep());

        final var content = new HBox(16, createList(), createForm());
        getDialogPane().setContent(content);
        // The theme has a narrow limit for the dialogs
        getDialogPane().setMaxWidth(Double.MAX_VALUE);
        getDialogPane().setMinWidth(860);
        problem.setMinHeight(Region.USE_PREF_SIZE);
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        list.getSelectionModel().select(Math.max(0, environments.environments().indexOf(environments.selected())));

        getDialogPane().lookupButton(ButtonType.OK).addEventFilter(ActionEvent.ACTION, event -> {
            if (read().isEmpty()) {
                event.consume();
            }
        });
        setResultConverter(button -> ButtonType.OK.equals(button) ? read().orElse(null) : null);
    }

    private VBox createList() {
        final var add = new Button("Add");
        add.setOnAction(_ -> add(new Draft(null, "New", "https://", List.of(), false)));
        final var copy = new Button("Copy");
        copy.setOnAction(_ -> add(list.getSelectionModel().getSelectedItem().copy()));
        removeButton.setOnAction(_ -> {
            list.getItems().remove(list.getSelectionModel().getSelectedItem());
            updateRemoveButton();
        });
        List.of(add, copy, removeButton).forEach(button -> {
            button.getStyleClass().add(Styles.SMALL);
            button.setMinWidth(Region.USE_PREF_SIZE);
        });
        updateRemoveButton();
        VBox.setVgrow(list, Priority.ALWAYS);
        final var box = new VBox(8, list, new HBox(6, add, copy, removeButton));
        box.setMinWidth(Region.USE_PREF_SIZE);
        return box;
    }

    private VBox createForm() {
        server.setPromptText("https://test.company.com/api");
        VBox.setVgrow(variables, Priority.ALWAYS);
        final var form = new VBox(6, Nodes.label("Name", "parameter-name"), name, Nodes.label("Server", "parameter-name"), server, production,
            Nodes.label("Variables", "parameter-name"), variables,
            Nodes.wrapped("All of these are saved in the workspace, for everybody who has it. Of a secret only the name is saved there.", "hint", "small"),
            problem);
        HBox.setHgrow(form, Priority.ALWAYS);
        return form;
    }

    private void add(Draft draft) {
        list.getItems().add(draft);
        list.getSelectionModel().select(draft);
        updateRemoveButton();
        name.requestFocus();
        name.selectAll();
    }

    private void updateRemoveButton() {
        removeButton.setDisable(list.getItems().size() < 2);
    }

    private void show(Draft draft) {
        if (draft == null) {
            return;
        }
        filling = true;
        name.setText(draft.name);
        server.setText(draft.server);
        variables.show(draft.variables);
        production.setSelected(draft.production);
        filling = false;
    }

    private void keep() {
        final var draft = list.getSelectionModel().getSelectedItem();
        if (filling || draft == null) {
            return;
        }
        draft.name = name.getText();
        draft.server = server.getText();
        draft.variables = variables.read();
        draft.production = production.isSelected();
        problem.setText("");
        list.refresh();
    }

    /**
     * What was entered, or nothing when it is wrong, after showing where.
     */
    private Optional<Changed> read() {
        final var names = new HashSet<String>();
        for (final var draft : list.getItems()) {
            try {
                draft.check();
                if (!names.add(draft.name.strip())) {
                    throw new ApiException("There is already an environment with this name.");
                }
            } catch (ApiException exception) {
                list.getSelectionModel().select(draft);
                problem.setText(exception.getMessage());
                return Optional.empty();
            }
        }
        final var ids = new ArrayList<>(takenIds);
        list.getItems().stream().map(draft -> draft.id).filter(Objects::nonNull).forEach(ids::add);
        final var environments = new ArrayList<Environment>();
        final var secrets = new HashMap<String, Map<String, String>>();
        var selected = "";
        for (final var draft : list.getItems()) {
            final var id = draft.id == null ? FileNames.create(draft.name, "environment", ids) : draft.id;
            ids.add(id);
            environments.add(draft.read(id));
            secrets.put(id, draft.valuesOf(true));
            selected = draft == list.getSelectionModel().getSelectedItem() ? id : selected;
        }
        return Optional.of(new Changed(new EnvironmentList(selected, List.copyOf(environments)), secrets));
    }

    /**
     * What the user wants now.
     *
     * @param secrets the values of the secret variables of each environment, by its id
     */
    record Changed(EnvironmentList environments, Map<String, Map<String, String>> secrets) {
    }

    /**
     * An environment which is being changed, so it may be wrong for a while.
     */
    private static final class Draft {

        /** Null for a new one. */
        private final String id;
        private String name;
        private String server;
        private List<VariableForm.Variable> variables;
        private boolean production;

        private Draft(String id, String name, String server, List<VariableForm.Variable> variables, boolean production) {
            this.id = id;
            this.name = name;
            this.server = server;
            this.variables = variables;
            this.production = production;
        }

        private Draft(Environment environment, Map<String, String> secrets) {
            this(environment.id(), environment.name(), environment.server(), Stream.concat(
                environment.variables().entrySet().stream().map(entry -> new VariableForm.Variable(entry.getKey(), entry.getValue(), false)),
                environment.secrets().stream().map(secret -> new VariableForm.Variable(secret, secrets.getOrDefault(secret, ""), true))).toList(),
                environment.production());
        }

        private Draft copy() {
            return new Draft(null, name + " copy", server, variables, production);
        }

        private void check() {
            if (name.isBlank()) {
                throw new ApiException("Enter a name.");
            }
            if (!server.strip().matches("(?i)(https?://|\\{\\{).+")) {
                throw new ApiException("The address of the server must start with http:// or https://");
            }
            final var names = new HashSet<String>();
            for (final var variable : variables) {
                if (variable.name().isEmpty()) {
                    throw new ApiException("A variable has a value, but no name.");
                }
                if (!names.add(variable.name())) {
                    throw new ApiException("There are two variables with the name " + variable.name() + ".");
                }
            }
        }

        private Environment read(String newId) {
            final var secrets = variables.stream().filter(VariableForm.Variable::secret).map(VariableForm.Variable::name).toList();
            return new Environment(newId, name.strip(), server.strip(), valuesOf(false), secrets, production);
        }

        private Map<String, String> valuesOf(boolean secret) {
            final var values = new LinkedHashMap<String, String>();
            variables.stream().filter(variable -> variable.secret() == secret).forEach(variable -> values.put(variable.name(), variable.value()));
            return values;
        }

    }

    private static final class DraftCell extends ListCell<Draft> {

        @Override
        protected void updateItem(Draft draft, boolean empty) {
            super.updateItem(draft, empty);
            setText(empty || draft == null ? null : draft.name + (draft.production ? "  (production)" : ""));
        }

    }

}
