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
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.http.HttpExecutor;
import org.apiexplorer.http.OAuthTokens;
import org.apiexplorer.openapi.Operation;
import org.apiexplorer.service.SettingService;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The content of the window: the workspace, the API and its endpoints on the left, and next to them the endpoint in use.
 */
public class MainView extends BorderPane {

    private static final String EXAMPLE = "https://petstore3.swagger.io/api/v3/openapi.json";
    private static final KeyCombination SEARCH = Command.shortcut(KeyCode.K);
    private static final KeyCombination PALETTE = Command.shortcut(KeyCode.P, KeyCombination.SHIFT_DOWN);

    private final HttpExecutor httpExecutor;
    private final OAuthTokens tokens;
    private final SettingService settingService;
    private final EndpointTree endpoints;
    private final WorkspaceBar workspaceBar;
    private final SettingsButton settingsButton;

    private final TextField search = new TextField();
    private final BorderPane content = new BorderPane();
    private final Label title = Nodes.label("", Styles.TITLE_4);
    private final ComboBox<Environment> environments = new ComboBox<>();
    private final Label production = Nodes.badge("PRODUCTION", "status", "status-error");
    private final Label server = Nodes.label("", "hint");
    private final HBox toolbar = new HBox(12);

    /** What was opened of each API. What was filled in is still there when the user comes back to it. */
    private final Map<ApiSession, EndpointTabs> opened = new IdentityHashMap<>();
    private final CommandPalette palette = new CommandPalette(this::commands, this::operations, this::openFromPalette);
    /** The API in use, or null. */
    private ApiSession session;

    public MainView(HttpExecutor httpExecutor, OAuthTokens tokens, SettingService settingService, EndpointTree endpoints,
                    WorkspaceBar workspaceBar, SettingsButton settingsButton, String version) {
        this.httpExecutor = httpExecutor;
        this.tokens = tokens;
        this.settingService = settingService;
        this.endpoints = endpoints;
        this.workspaceBar = workspaceBar;
        this.settingsButton = settingsButton;

        createToolbar();
        final var sidebar = createSidebar(version);
        SplitPane.setResizableWithParent(sidebar, false);
        final var split = new SplitPane(sidebar, content);
        split.setDividerPositions(0.24);
        setCenter(split);
        getChildren().add(palette);
        addEventFilter(KeyEvent.KEY_PRESSED, this::handleShortcut);

        settingsButton.setOnChanged(() -> opened.values().forEach(EndpointTabs::applySettings));
        endpoints.setOnSelected(this::open);
        endpoints.setOnOpenedInTab(operation -> opened.get(session).openNew(operation));
        endpoints.setOnOpenedBeside(operation -> opened.get(session).openBeside(operation));
        endpoints.setOnFavoriteToggled(operation -> session.toggleFavorite(operation));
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
            content.setTop(null);
            content.setCenter(workspaceBar.hasApis() ? new StackPane(Nodes.label("Choose an API on the left.", "hint")) : createWelcome());
            endpoints.setOperations(List.of(), null, HandyEndpoints.NONE);
            return;
        }
        showEnvironments();
        if (!changed) {
            return;
        }
        if (palette.isOpen()) {
            // What is in it is about another API
            palette.close();
        }
        final var document = session.document();
        title.setText(document.title() + (document.version().isEmpty() ? "" : "  " + document.version()));
        content.setTop(toolbar);
        search.clear();
        final var tabs = opened.computeIfAbsent(session, this::createTabs);
        final var current = tabs.current();
        endpoints.setOperations(document.operations(), current == null ? null : current.operation(), session.endpoints().get());
        content.setCenter(tabs);
    }

    private EndpointTabs createTabs(ApiSession added) {
        added.endpoints().addListener((_, _, changed) -> {
            if (added == session) {
                endpoints.setEndpoints(changed);
            }
        });
        return new EndpointTabs(operation -> new EndpointView(added, operation, httpExecutor, tokens, settingService,
            this::editEnvironments, workspaceBar), view -> {
            if (added == session) {
                endpoints.select(view == null ? null : view.operation());
            }
        });
    }

    private void close(ApiSession closed) {
        final var tabs = opened.remove(closed);
        if (tabs != null) {
            tabs.close();
        }
    }

    private void open(Operation operation) {
        opened.get(session).open(operation);
    }

    private void openFromPalette(Operation operation) {
        open(operation);
        opened.get(session).focusCurrent();
    }

    private List<Operation> operations() {
        return session == null ? List.of() : session.document().operations();
    }

    /**
     * What can be done now, wherever it is in the window.
     */
    private List<Command> commands() {
        final var found = new ArrayList<Command>();
        if (session != null) {
            final var tabs = opened.get(session);
            session.others().forEach(environment -> found.add(new Command(Command.ENVIRONMENT, "Switch to " + environment.name(), () -> use(environment))
                .withHint((environment.production() ? "Production · " : "") + environment.server())));
            found.add(new Command(Command.ENVIRONMENT, "Edit the environments…", this::editEnvironments));
            found.add(new Command(Command.ENVIRONMENT, "Authorize…", this::askCredentials).withHint("For " + session.environment().name()));
            if (tabs.current() != null) {
                found.addAll(tabs.current().commands());
            }
            found.addAll(createValuesCommands());
            found.addAll(tabs.commands());
        }
        found.addAll(workspaceBar.commands());
        found.add(new Command(Command.WINDOW, "Settings…", settingsButton::fire).withHint("Theme, tabs of a response, proxy"));
        found.add(new Command(Command.WINDOW, "Search the endpoints", this::focusSearch).withKeys(SEARCH));
        return found;
    }

    /**
     * The saved values, first those of the endpoint in use. The others open their endpoint too.
     */
    private List<Command> createValuesCommands() {
        final var current = opened.get(session).current();
        final var byKey = operations().stream().collect(Collectors.toMap(Operation::key, operation -> operation, (first, _) -> first));
        return session.values().get().stream().filter(saved -> byKey.containsKey(saved.endpoint()))
            .sorted(Comparator.comparing(saved -> current == null || !current.operation().key().equals(saved.endpoint())))
            .map(saved -> new Command(Command.VALUES, "Fill in " + saved.name(), () -> {
                openFromPalette(byKey.get(saved.endpoint()));
                opened.get(session).current().fill(saved);
            }).withHint(saved.endpoint())).toList();
    }

    private void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }

    /**
     * Makes room for the palette over everything else.
     */
    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        palette.resizeRelocate(0, 0, getWidth(), getHeight());
    }

    private void showEnvironments() {
        final var current = session.environment();
        // Not a choice of the user, so nothing has to be saved
        environments.setOnAction(null);
        environments.getItems().setAll(session.environments().get().environments());
        environments.setValue(current);
        environments.setOnAction(_ -> use(environments.getValue()));
        server.setText(current.server());
        Nodes.show(production, current.production());
    }

    private void use(Environment environment) {
        workspaceBar.select(session, environment);
        showEnvironments();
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
        final var typed = !event.isControlDown() && !event.isMetaDown() && !event.getCode().isFunctionKey();
        if (typed) {
            return;
        }
        if (PALETTE.match(event)) {
            event.consume();
            if (palette.isOpen()) {
                palette.close();
            } else {
                palette.open();
            }
            return;
        }
        if (palette.isOpen()) {
            // The rest of the window waits
            return;
        }
        commands().stream().filter(command -> command.isFor(event)).findFirst().ifPresent(command -> {
            event.consume();
            command.action().run();
        });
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

    private VBox createSidebar(String version) {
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

        final var commandsButton = new Button("Commands");
        commandsButton.setMinWidth(USE_PREF_SIZE);
        commandsButton.setTooltip(new Tooltip("Everything from the keyboard (" + PALETTE.getDisplayText() + ")"));
        commandsButton.setOnAction(_ -> palette.open());
        final var footer = new HBox(10, settingsButton, commandsButton, Nodes.space(), Nodes.label(version, "hint", "small"));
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

}
