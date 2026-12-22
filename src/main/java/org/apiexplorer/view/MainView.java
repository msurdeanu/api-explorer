package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.http.HttpExecutor;
import org.apiexplorer.http.OAuthTokens;
import org.apiexplorer.openapi.Operation;
import org.apiexplorer.service.SettingService;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The content of the window: the workspace, the API and its endpoints on the left, and next to them the endpoint in use.
 */
public class MainView extends BorderPane {

    private static final String EXAMPLE = "https://petstore3.swagger.io/api/v3/openapi.json";

    private final HttpExecutor httpExecutor;
    private final OAuthTokens tokens;
    private final SettingService settingService;
    private final EndpointTree endpoints;
    private final WorkspaceBar workspaceBar;

    private final TextField search = new TextField();
    private final BorderPane content = new BorderPane();
    private final Label title = Nodes.label("", Styles.TITLE_4);
    private final ComboBox<Environment> environments = new ComboBox<>();
    private final Label production = Nodes.badge("PRODUCTION", "status", "status-error");
    private final Label server = Nodes.label("", "hint");
    private final HBox toolbar = new HBox(12);

    /** What was opened of each API. */
    private final Map<ApiSession, OpenApi> opened = new IdentityHashMap<>();
    /** The API in use, or null. */
    private ApiSession session;
    private EndpointView shown;

    public MainView(HttpExecutor httpExecutor, OAuthTokens tokens, SettingService settingService, EndpointTree endpoints,
                    WorkspaceBar workspaceBar, SettingsButton settingsButton, String version) {
        this.httpExecutor = httpExecutor;
        this.tokens = tokens;
        this.settingService = settingService;
        this.endpoints = endpoints;
        this.workspaceBar = workspaceBar;

        createToolbar();
        final var sidebar = createSidebar(settingsButton, version);
        SplitPane.setResizableWithParent(sidebar, false);
        final var split = new SplitPane(sidebar, content);
        split.setDividerPositions(0.24);
        setCenter(split);
        addEventFilter(KeyEvent.KEY_PRESSED, this::handleShortcut);

        settingsButton.setOnChanged(() -> opened.values().forEach(api -> api.views.values().forEach(EndpointView::applySettings)));
        endpoints.setOnSelected(this::open);
        workspaceBar.setOnOpened(this::show);
        workspaceBar.setOnClosed(this::close);
        show(null);
        workspaceBar.start(settingService.isOn(SettingKey.OPEN_LAST_DOCUMENT));
    }

    /**
     * Shows an API as it was left, or nothing while there is none.
     */
    private void show(ApiSession newSession) {
        final var changed = session != newSession;
        session = newSession;
        if (session == null) {
            shown = null;
            content.setTop(null);
            content.setCenter(workspaceBar.hasApis() ? new StackPane(Nodes.label("Choose an API on the left.", "hint")) : createWelcome());
            endpoints.setOperations(List.of(), null);
            return;
        }
        showEnvironments();
        if (!changed) {
            return;
        }
        final var document = session.document();
        title.setText(document.title() + (document.version().isEmpty() ? "" : "  " + document.version()));
        content.setTop(toolbar);
        search.clear();
        final var api = opened.computeIfAbsent(session, _ -> new OpenApi());
        endpoints.setOperations(document.operations(), api.operation);
        if (api.operation == null) {
            shown = null;
            content.setCenter(new StackPane(Nodes.label("Choose an endpoint on the left, or press Ctrl+K to search for one.", "hint")));
        } else {
            open(api.operation);
        }
    }

    private void close(ApiSession closed) {
        final var api = opened.remove(closed);
        if (api != null) {
            api.views.values().forEach(closed.responses()::forget);
        }
    }

    private void open(Operation operation) {
        final var current = session;
        final var api = opened.get(current);
        api.operation = operation;
        shown = api.views.computeIfAbsent(operation, _ -> new EndpointView(current, operation, httpExecutor, tokens, settingService,
            this::editEnvironments));
        content.setCenter(shown);
    }

    private void showEnvironments() {
        final var current = session.environment();
        // Not a choice of the user, so nothing has to be saved
        environments.setOnAction(null);
        environments.getItems().setAll(session.environments().get().environments());
        environments.setValue(current);
        environments.setOnAction(_ -> {
            workspaceBar.select(session, environments.getValue());
            showEnvironments();
        });
        server.setText(current.server());
        Nodes.show(production, current.production());
    }

    private void editEnvironments() {
        final var current = session;
        final var dialog = new EnvironmentsDialog(getScene().getWindow(), current.environments().get(),
            environment -> current.secretsOf(environment).variables(), workspaceBar.takenEnvironmentIds(current));
        dialog.showAndWait().ifPresent(changed -> {
            workspaceBar.save(current, changed);
            showEnvironments();
        });
    }

    private void askCredentials() {
        try {
            if (new CredentialsDialog(getScene().getWindow(), session).askAndSave()) {
                tokens.clear();
            }
        } catch (ApiException exception) {
            final var alert = new Alert(Alert.AlertType.ERROR, exception.getMessage());
            alert.initOwner(getScene().getWindow());
            alert.setHeaderText("The credentials could not be saved");
            alert.showAndWait();
        }
    }

    private void handleShortcut(KeyEvent event) {
        if (event.getCode() == KeyCode.F11 && shown != null) {
            shown.toggleRequest();
            event.consume();
        }
        if (!event.isShortcutDown()) {
            return;
        }
        if (event.getCode() == KeyCode.K) {
            search.requestFocus();
            search.selectAll();
            event.consume();
        } else if (event.getCode() == KeyCode.F && shown != null) {
            shown.focusSearch();
            event.consume();
        } else if (event.getCode() == KeyCode.ENTER && shown != null) {
            shown.send();
            event.consume();
        }
    }

    private void createToolbar() {
        environments.setConverter(new TextConverter<>(Environment::name));
        environments.setMinWidth(160);
        final var edit = new Button("Edit…");
        edit.setMinWidth(USE_PREF_SIZE);
        edit.setOnAction(_ -> editEnvironments());
        server.setMinWidth(0);
        final var authorize = new Button("Authorize");
        authorize.setMinWidth(90);
        authorize.setOnAction(_ -> askCredentials());
        title.setMinWidth(120);
        toolbar.getChildren().addAll(title, Nodes.space(), server, production, environments, edit, authorize);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().addAll("toolbar", "main-toolbar");
    }

    private VBox createSidebar(SettingsButton settingsButton, String version) {
        search.setPromptText("Search endpoints (Ctrl+K)");
        search.textProperty().addListener((_, _, text) -> endpoints.filter(text));
        search.setOnAction(_ -> endpoints.selectFirst());
        search.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                search.clear();
            } else if (event.getCode() == KeyCode.DOWN) {
                endpoints.selectFirst();
            }
        });
        VBox.setVgrow(endpoints, Priority.ALWAYS);

        final var footer = new HBox(10, settingsButton, Nodes.space(), Nodes.label(version, "hint", "small"));
        footer.setAlignment(Pos.CENTER_LEFT);
        final var sidebar = new VBox(workspaceBar, search, endpoints, footer);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setMinWidth(240);
        return sidebar;
    }

    private Node createWelcome() {
        final var example = new Hyperlink("Try it with the Petstore example");
        example.setOnAction(_ -> workspaceBar.add(EXAMPLE, ""));
        final var box = new VBox(10,
            Nodes.label("Add a Swagger or OpenAPI document", Styles.TITLE_3),
            Nodes.label("Add… on the left takes its address (the one of the Swagger UI page works too), or a JSON or YAML file.", "hint"),
            example);
        box.setAlignment(Pos.CENTER);
        return box;
    }

    /**
     * What was opened of an API. What was filled in is still there when the user comes back to it.
     */
    private static final class OpenApi {

        private final Map<Operation, EndpointView> views = new IdentityHashMap<>();
        /** The last one opened, or null. */
        private Operation operation;

    }

}
