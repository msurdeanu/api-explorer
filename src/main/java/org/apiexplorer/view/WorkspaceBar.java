package org.apiexplorer.view;

import javafx.beans.value.ObservableValue;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.EnvironmentList;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.domain.SavedValues;
import org.apiexplorer.domain.Workspace;
import org.apiexplorer.openapi.ApiDocument;
import org.apiexplorer.openapi.LoadedDocument;
import org.apiexplorer.service.ApiService;
import org.apiexplorer.service.SecretService;
import org.apiexplorer.service.WorkspaceService;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Chooses the workspace, and the API in it. The APIs which were opened stay open, so that coming back to one of them finds
 * it as it was left.
 */
@Slf4j
public class WorkspaceBar extends VBox {

    private static final String NO_LONGER_THERE = "The API is no longer in the workspace.";

    private final WorkspaceService workspaceService;
    private final ApiService apiService;
    private final SecretService secretService;

    private final MenuButton workspaceMenu = new MenuButton("Workspace");
    private final ComboBox<Api> apis = new ComboBox<>();
    private final Button addButton = new Button("Add…");
    private final MenuButton apiMenu = new MenuButton("⋯");
    private final Label status = Nodes.wrapped("", "hint", "small");
    private final Label problems = Nodes.wrapped("", "failure", "small");
    private final HBox changedNotice = new HBox(4);
    /** Kept here because a listener does not keep it. */
    private final ObservableValue<Boolean> windowFocus = sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::focusedProperty);

    private final Map<Key, OpenApi> sessions = new HashMap<>();
    private final KeptResponses responses = new KeptResponses();
    private Workspace workspace;
    /** The id of the API in use, or null. */
    private String currentId;
    private Task<?> loading;
    /** The address which could not be read, to be corrected. */
    private String failedAddress = "";

    /** Called with the API to show, or with null while there is none. */
    @Setter
    private Consumer<ApiSession> onOpened = _ -> { };
    /** Called with what will not be shown again. */
    @Setter
    private Consumer<ApiSession> onClosed = _ -> { };

    public WorkspaceBar(WorkspaceService workspaceService, ApiService apiService, SecretService secretService) {
        super(8);
        this.workspaceService = workspaceService;
        this.apiService = apiService;
        this.secretService = secretService;

        workspaceMenu.setMaxWidth(Double.MAX_VALUE);
        workspaceMenu.setTooltip(new Tooltip("The workspace"));
        apis.setConverter(new TextConverter<>(Api::label));
        apis.setPromptText("No APIs yet");
        apis.setMaxWidth(Double.MAX_VALUE);
        apis.setMinWidth(0);
        HBox.setHgrow(apis, Priority.ALWAYS);
        addButton.setMinWidth(USE_PREF_SIZE);
        addButton.setTooltip(new Tooltip("Adds a Swagger / OpenAPI document to the workspace"));
        addButton.setOnAction(_ -> askAndAdd());
        apiMenu.setMinWidth(USE_PREF_SIZE);
        apiMenu.setTooltip(new Tooltip("More about this API"));
        final var apiRow = new HBox(6, apis, addButton, apiMenu);
        apiRow.setAlignment(Pos.CENTER_LEFT);

        final var reload = new Hyperlink("Reload");
        reload.setMinWidth(USE_PREF_SIZE);
        reload.setOnAction(_ -> reload());
        changedNotice.getChildren().addAll(Nodes.wrapped("The files were changed outside the application.", "small"), reload);
        changedNotice.setAlignment(Pos.CENTER_LEFT);
        Nodes.show(changedNotice, false);
        Nodes.show(problems, false);
        getChildren().addAll(workspaceMenu, apiRow, status, problems, changedNotice);
        fillWorkspaceMenu();
        showApis();
        windowFocus.addListener((_, _, focused) -> {
            if (Boolean.TRUE.equals(focused)) {
                checkChanged();
            }
        });
    }

    /**
     * Opens the workspace used last.
     */
    void start(boolean openApi) {
        openWorkspace(workspaceService::openLast, openApi);
    }

    boolean hasApis() {
        return workspace != null && !workspace.apis().isEmpty();
    }

    void openFolder(Path directory) {
        openWorkspace(() -> workspaceService.open(directory), true);
    }

    void create(Path directory, String name) {
        openWorkspace(() -> workspaceService.create(directory, name), true);
    }

    void importArchive(Path archive, Path parent) {
        openWorkspace(() -> workspaceService.importArchive(archive, parent), true);
    }

    /**
     * Adds an API, or opens it when the workspace already has it.
     *
     * @param name may be blank, for the title of the document
     */
    void add(String source, String name) {
        final var address = source.strip().replaceAll("^\"|\"$", "");
        if (workspace == null || address.isEmpty() || openSource(address)) {
            return;
        }
        run("Reading the document…", () -> apiService.load(address), loaded -> {
            failedAddress = "";
            // The address of a Swagger UI page became the one of its document
            if (openSource(loaded.document().source())) {
                return;
            }
            final var saved = change(() -> {
                final var added = apiService.add(workspace, name, loaded);
                currentId = added.api().id();
                return added.workspace();
            });
            if (saved) {
                workspace.find(currentId).ifPresent(api -> show(api, loaded.document(), ""));
            }
        }, () -> failedAddress = address);
    }

    /**
     * Saves the environments of an API, together with the secrets, which stay on this computer.
     */
    void save(ApiSession session, EnvironmentsDialog.Changed changed) {
        final var environments = changed.environments();
        change(() -> {
            final var api = apiOf(session);
            final var current = currentOf(session);
            workspace = apiService.save(workspace, api.withEnvironments(environments.environments()));
            try {
                current.saveSecrets(environments, changed.secrets());
            } finally {
                // The files already have them
                current.environments().set(environments);
            }
            select(current, environments.selected());
            return workspace;
        });
    }

    /**
     * Saves values for an endpoint, in place of the previous ones with the same id.
     *
     * @return whether it could be done
     */
    boolean saveValues(ApiSession session, SavedValues values) {
        return changeValues(session, api -> apiService.saveValues(workspace, api, values));
    }

    boolean deleteValues(ApiSession session, SavedValues values) {
        return changeValues(session, api -> apiService.deleteValues(workspace, api, values.id()));
    }

    private boolean changeValues(ApiSession session, Function<Api, Workspace> action) {
        return change(() -> {
            final var changed = action.apply(apiOf(session));
            changed.find(session.apiId()).ifPresent(api -> currentOf(session).values().set(api.values()));
            return changed;
        });
    }

    /**
     * The API of a session as it is now, if its workspace is still the one in use.
     */
    private Api apiOf(ApiSession session) {
        if (!session.directory().equals(workspace.directory())) {
            throw new ApiException("Another workspace was opened, so nothing was saved.");
        }
        return workspace.find(session.apiId()).orElseThrow(() -> new ApiException(NO_LONGER_THERE));
    }

    /**
     * The session in use for the same API, because its document may have been read again while the user was editing.
     */
    private ApiSession currentOf(ApiSession session) {
        final var open = sessions.get(new Key(session.directory(), session.apiId()));
        return open == null ? session : open.session();
    }

    /**
     * An API as it is now, because it may have been changed while its document was read.
     */
    private Api findAgain(Api api) {
        return workspace.find(api.id()).filter(found -> found.source().equals(api.source())).orElseThrow(() -> new ApiException(NO_LONGER_THERE));
    }

    void select(ApiSession session, Environment environment) {
        session.select(environment);
        remember(() -> workspaceService.selectEnvironment(session.directory(), session.apiId(), environment.id()));
    }

    List<String> takenEnvironmentIds(ApiSession session) {
        return workspace.find(session.apiId()).map(api -> apiService.findEnvironmentIds(workspace, api)).orElse(List.of());
    }

    /**
     * What can be done with the APIs and with the workspaces, the same as in the two menus.
     */
    List<Command> commands() {
        final var found = new ArrayList<Command>();
        if (workspace != null) {
            workspace.apis().stream().filter(api -> !api.id().equals(currentId))
                .forEach(api -> found.add(new Command(Command.API, "Open " + api.label(), () -> open(api, false))));
            found.add(new Command(Command.API, "Add an API…", addButton::fire));
        }
        apiMenu.getItems().forEach(item -> addCommand(found, Command.API, item));
        workspaceMenu.getItems().forEach(item -> addCommand(found, Command.WORKSPACE, item));
        return found;
    }

    private static void addCommand(List<Command> commands, String category, MenuItem item) {
        final var current = item instanceof RadioMenuItem choice && choice.isSelected();
        if (item.getText() != null && !item.isDisable() && !current) {
            commands.add(new Command(category, (item instanceof RadioMenuItem ? "Open " : "") + item.getText(), item::fire));
        }
    }

    /**
     * Reads the files again, and keeps what was filled in and received.
     */
    void reload() {
        if (workspace == null) {
            return;
        }
        final var directory = workspace.directory();
        run("Reading the workspace…", () -> workspaceService.open(directory), refreshed -> {
            showWorkspace(refreshed);
            openCurrent();
        }, () -> { });
    }

    /**
     * Brings what is already open up to date with the files, which may have been changed.
     */
    private void refreshSessions() {
        for (final var key : List.copyOf(sessions.keySet())) {
            if (!key.directory().equals(workspace.directory())) {
                continue;
            }
            final var open = sessions.get(key);
            final var environments = open.session().environments();
            workspace.find(key.apiId()).ifPresent(api -> open.session().values().set(api.values()));
            workspace.find(key.apiId()).filter(api -> api.source().equals(open.source()) && !api.environments().isEmpty()).ifPresentOrElse(
                api -> environments.set(new EnvironmentList(environments.get().selectedId(), api.environments())), () -> close(key));
        }
    }

    private void openWorkspace(Callable<Workspace> work, boolean openApi) {
        run("Opening the workspace…", work, opened -> {
            currentId = workspaceService.findApi(opened.directory()).orElse(null);
            showWorkspace(opened);
            if (openApi) {
                openCurrent();
            } else {
                currentId = null;
                showApis();
                onOpened.accept(null);
            }
        }, () -> { });
    }

    /**
     * Opens the API in use, or the first one when that is no longer there.
     */
    private void openCurrent() {
        final var api = workspace.find(currentId).or(() -> workspace.apis().stream().findFirst()).orElse(null);
        if (api == null) {
            currentId = null;
            showApis();
            onOpened.accept(null);
        } else {
            open(api, false);
        }
    }

    private void showWorkspace(Workspace opened) {
        workspace = opened;
        refreshSessions();
        Nodes.show(changedNotice, false);
        Nodes.show(problems, !opened.problems().isEmpty());
        problems.setText(String.join("\n", opened.problems()));
        final var count = opened.apis().size();
        showStatus(count == 1 ? "1 API" : count + " APIs", false);
        fillWorkspaceMenu();
        showApis();
    }

    /**
     * Opens an API of the workspace.
     *
     * @param again whether to read the document also when it is already open
     */
    private void open(Api api, boolean again) {
        final var directory = workspace.directory();
        currentId = api.id();
        showApis();
        remember(() -> workspaceService.selectApi(directory, api.id()));
        final var open = sessions.get(new Key(directory, api.id()));
        final var session = open == null ? null : open.session();
        onOpened.accept(session);
        if (session == null || again) {
            run("Reading the document…", () -> apiService.open(directory, api), opened ->
                workspace.find(api.id()).filter(found -> found.source().equals(api.source()))
                    .ifPresent(found -> show(found, opened.document(), opened.notice())), () -> { });
        } else {
            Background.cancel(loading);
            showEndpoints(session.document(), "");
        }
    }

    private void show(Api api, ApiDocument document, String notice) {
        final var complete = apiService.complete(workspace, api, document);
        if (!complete.equals(api)) {
            try {
                workspace = apiService.save(workspace, complete);
            } catch (ApiException exception) {
                // Such as a folder which can only be read. It is good enough for now
                log.warn("The API {} could not be completed.", api.id(), exception);
            }
        }
        final var directory = workspace.directory();
        final var environments = new EnvironmentList(workspaceService.findEnvironment(directory, api.id()), complete.environments());
        final var key = new Key(directory, api.id());
        close(key);
        final var session = new ApiSession(directory, api.id(), document, environments, workspaceService.findEndpoints(directory, api.id()),
            secretService, responses);
        session.values().set(complete.values());
        session.endpoints().addListener((_, _, changed) -> remember(() -> workspaceService.saveEndpoints(directory, api.id(), changed)));
        sessions.put(key, new OpenApi(api.source(), session));
        currentId = api.id();
        remember(() -> workspaceService.selectApi(directory, api.id()));
        showApis();
        showEndpoints(document, notice);
        onOpened.accept(session);
    }

    private void close(Key key) {
        final var open = sessions.remove(key);
        if (open != null) {
            onClosed.accept(open.session());
        }
    }

    /**
     * Whether there is already an API with this document, which is opened.
     */
    private boolean openSource(String source) {
        final var found = workspace.apis().stream().filter(api -> api.isRemote() && api.source().equals(source)).findFirst();
        found.ifPresent(api -> open(api, false));
        return found.isPresent();
    }

    /**
     * Changes the files of the workspace.
     *
     * @return whether it could be done
     */
    private boolean change(Supplier<Workspace> action) {
        try {
            workspace = action.get();
            showApis();
            return true;
        } catch (ApiException exception) {
            showStatus(exception.getMessage(), true);
            checkChanged();
            return false;
        }
    }

    /**
     * Saves what is in use, which is not worth stopping the user for when it fails.
     */
    private void remember(Runnable action) {
        try {
            action.run();
        } catch (ApiException exception) {
            log.warn("What is in use could not be saved.", exception);
        }
    }

    /**
     * Runs in the background, in place of what was started before.
     */
    private <T> void run(String progress, Callable<T> work, Consumer<T> onResult, Runnable onFailure) {
        Background.cancel(loading);
        showStatus(progress, false);
        loading = Background.run(work, result -> {
            loading = null;
            onResult.accept(result);
        }, failure -> {
            loading = null;
            onFailure.run();
            showStatus(failure, true);
        });
    }

    private void checkChanged() {
        final var checked = workspace;
        if (checked != null) {
            Background.run(() -> workspaceService.isChanged(checked),
                changed -> Nodes.show(changedNotice, changed && workspace != null && checked.directory().equals(workspace.directory())),
                failure -> log.warn("The workspace could not be checked. {}", failure));
        }
    }

    private void showStatus(String text, boolean failure) {
        status.getStyleClass().setAll("label", "small", failure ? "failure" : "hint");
        status.setText(text);
    }

    private void showEndpoints(ApiDocument document, String notice) {
        final var count = document.operations().size();
        showStatus(count + (count == 1 ? " endpoint" : " endpoints") + (notice.isEmpty() ? "" : ". " + notice), !notice.isEmpty());
    }

    private void showApis() {
        // Not a choice of the user, so nothing has to be opened
        apis.setOnAction(null);
        apis.getItems().setAll(workspace == null ? List.of() : workspace.apis());
        final var current = workspace == null ? null : workspace.find(currentId).orElse(null);
        apis.setValue(current);
        apis.setOnAction(_ -> {
            if (apis.getValue() != null) {
                open(apis.getValue(), false);
            }
        });
        addButton.setDisable(workspace == null);
        apiMenu.setDisable(current == null);
        apiMenu.getItems().setAll(current == null ? List.of() : createApiItems(current));
    }

    private void fillWorkspaceMenu() {
        workspaceMenu.setText(workspace == null ? "Workspace" : workspace.name());
        final var known = workspaceService.findAll();
        final var items = new ArrayList<MenuItem>();
        for (final var other : known) {
            final var same = known.stream().filter(one -> one.name().equals(other.name())).count() > 1;
            final var item = new RadioMenuItem(other.name() + (same ? "  (" + other.directory() + ")" : ""));
            item.setMnemonicParsing(false);
            item.setSelected(workspace != null && other.directory().equals(workspace.directory()));
            item.setOnAction(_ -> openFolder(other.directory()));
            items.add(item);
        }
        items.add(new SeparatorMenuItem());
        items.add(createItem("New workspace…", this::askAndCreate));
        items.add(createItem("Open a folder…", this::askAndOpen));
        items.add(createItem("Import from a zip…", this::askAndImport));
        if (workspace != null) {
            items.add(new SeparatorMenuItem());
            items.add(createItem("Export to a zip…", this::askAndExport));
            items.add(createItem("Show the folder", () -> showFolder(workspace.directory())));
            items.add(createItem("Reload the files", this::reload));
            final var forget = createItem("Remove from the list…", this::askAndForget);
            forget.setDisable(known.size() < 2);
            items.add(forget);
        }
        workspaceMenu.getItems().setAll(items);
    }

    private List<MenuItem> createApiItems(Api api) {
        final var items = new ArrayList<MenuItem>();
        items.add(createItem("Reload the document", () -> open(api, true)));
        if (api.isRemote()) {
            items.add(createItem(api.copy().isEmpty() ? "Keep a copy of the document" : "Update the copy of the document", () -> saveCopy(api)));
            if (!api.copy().isEmpty()) {
                items.add(createItem("Delete the copy of the document", () -> change(() -> apiService.deleteCopy(workspace, api))));
            }
        } else {
            items.add(createItem("Replace the document…", () -> {
                final var file = AddApiDialog.chooseFile(getScene().getWindow());
                if (file != null) {
                    replaceDocument(api, file.getPath());
                }
            }));
        }
        items.add(new SeparatorMenuItem());
        items.add(createItem("Rename…", () -> askAndRename(api)));
        items.add(createItem("Delete…", () -> askAndDelete(api)));
        return items;
    }

    private static MenuItem createItem(String text, Runnable action) {
        final var item = new MenuItem(text);
        item.setOnAction(_ -> action.run());
        return item;
    }

    private void saveCopy(Api api) {
        runOnDocument(api.source(), loaded -> {
            if (change(() -> apiService.saveCopy(workspace, findAgain(api), loaded))) {
                showStatus("The copy is in the workspace. It is used when the server does not answer.", false);
            }
        });
    }

    void replaceDocument(Api api, String file) {
        runOnDocument(file, loaded -> {
            if (change(() -> apiService.replaceDocument(workspace, findAgain(api), loaded))) {
                workspace.find(api.id()).ifPresent(changed -> open(changed, true));
            }
        });
    }

    private void runOnDocument(String source, Consumer<LoadedDocument> onResult) {
        run("Reading the document…", () -> apiService.load(source), onResult, () -> { });
    }

    private void askAndAdd() {
        new AddApiDialog(getScene().getWindow(), failedAddress).showAndWait().ifPresent(request -> add(request.address(), request.name()));
    }

    private void askAndCreate() {
        new NewWorkspaceDialog(getScene().getWindow(), workspaceService).showAndWait().ifPresent(request -> create(request.directory(), request.name()));
    }

    private void askAndOpen() {
        final var chooser = new DirectoryChooser();
        chooser.setTitle("The folder with workspace.yaml");
        final var chosen = chooser.showDialog(getScene().getWindow());
        if (chosen != null) {
            openFolder(chosen.toPath());
        }
    }

    private void askAndImport() {
        final var chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Workspace", "*.zip"));
        final var archive = chooser.showOpenDialog(getScene().getWindow());
        if (archive == null) {
            return;
        }
        final var parent = new DirectoryChooser();
        parent.setTitle("Where to put the folder of the workspace");
        final var chosen = parent.showDialog(getScene().getWindow());
        if (chosen != null) {
            importArchive(archive.toPath(), chosen.toPath());
        }
    }

    private void askAndExport() {
        final var chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Workspace", "*.zip"));
        chooser.setInitialFileName(workspace.directory().getFileName() + ".zip");
        final var target = chooser.showSaveDialog(getScene().getWindow());
        if (target != null) {
            final var exported = workspace;
            run("Saving the archive…", () -> {
                workspaceService.exportArchive(exported, target.toPath());
                return target;
            }, _ -> showStatus("Saved in " + target + ". It has the variables, but not the values of the secrets.", false), () -> { });
        }
    }

    private void askAndForget() {
        final var directory = workspace.directory();
        if (confirm("Remove " + workspace.name() + " from the list?",
            "Its files stay in " + directory + ". The secrets you entered for it on this computer are lost.")) {
            try {
                workspaceService.forget(directory);
                List.copyOf(sessions.keySet()).stream().filter(key -> key.directory().equals(directory)).forEach(this::close);
                // The other one may no longer be there, and then nothing is open
                Background.cancel(loading);
                workspace = null;
                currentId = null;
                Nodes.show(problems, false);
                Nodes.show(changedNotice, false);
                fillWorkspaceMenu();
                showApis();
                onOpened.accept(null);
                workspaceService.findAll().stream().findFirst().ifPresent(other -> openFolder(other.directory()));
            } catch (ApiException exception) {
                showStatus(exception.getMessage(), true);
            }
        }
    }

    private void askAndRename(Api api) {
        final var dialog = new TextInputDialog(api.label());
        dialog.initOwner(getScene().getWindow());
        dialog.setTitle("Rename");
        dialog.setHeaderText("The name of the API");
        dialog.showAndWait().map(String::strip).filter(name -> !name.isEmpty())
            .ifPresent(name -> change(() -> apiService.save(workspace, findAgain(api).withName(name))));
    }

    private void askAndDelete(Api api) {
        if (confirm("Delete " + api.label() + " from the workspace?",
            "Its files, with its environments, are deleted from " + workspace.directory() + ". So are your secrets for it.")
            && change(() -> apiService.delete(workspace, api))) {
            close(new Key(workspace.directory(), api.id()));
            // Another API may get the same id
            remember(() -> workspaceService.saveEndpoints(workspace.directory(), api.id(), HandyEndpoints.NONE));
            showStatus(api.label() + " was deleted.", false);
            openCurrent();
        }
    }

    private boolean confirm(String question, String details) {
        final var alert = new Alert(Alert.AlertType.CONFIRMATION, details);
        alert.initOwner(getScene().getWindow());
        alert.setHeaderText(question);
        return alert.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }

    private void showFolder(Path folder) {
        Background.run(() -> {
            try {
                Desktop.getDesktop().open(folder.toFile());
                return folder;
            } catch (IOException | UnsupportedOperationException exception) {
                throw new ApiException("The folder could not be opened: " + folder, exception);
            }
        }, _ -> { }, failure -> showStatus(failure, true));
    }

    private record Key(Path directory, String apiId) {
    }

    /**
     * What is open of an API.
     *
     * @param source the address of the document it was read from
     */
    private record OpenApi(String source, ApiSession session) {
    }

}
