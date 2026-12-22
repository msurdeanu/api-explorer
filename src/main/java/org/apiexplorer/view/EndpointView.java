package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.concurrent.Task;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.http.ApiRequest;
import org.apiexplorer.http.ApiResponse;
import org.apiexplorer.http.Header;
import org.apiexplorer.http.HttpExecutor;
import org.apiexplorer.http.OAuthTokens;
import org.apiexplorer.http.RequestBody;
import org.apiexplorer.http.RequestBuilder;
import org.apiexplorer.http.RequestInput;
import org.apiexplorer.http.Variables;
import org.apiexplorer.openapi.Operation;
import org.apiexplorer.openapi.SecurityScheme;
import org.apiexplorer.service.SettingService;

import java.nio.file.InvalidPathException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * An endpoint: what to send at the top, and what came back at the bottom. It is kept while the document is open, so what
 * was filled in is still there when the user comes back.
 */
final class EndpointView extends BorderPane {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final ApiSession session;
    private final Operation operation;
    private final HttpExecutor executor;
    private final OAuthTokens tokens;
    private final SettingService settingService;
    private final Runnable onEditEnvironments;

    private final ParameterForm parameters;
    private final BodyEditor body;
    private final TextArea headers = new TextArea();
    private final ResponsePane response;
    /** Has the response or the comparison in it. */
    private final BorderPane result = new BorderPane();
    private final SplitPane split = new SplitPane();
    private final ToggleButton hideButton = new ToggleButton("Hide request");
    private final Button sendButton = new Button("Send");
    private final MenuButton compareButton = new MenuButton("Compare with");

    private Task<?> sending;
    /** Where the request ends, kept while it is hidden. */
    private double divider;
    /** The comparison shown in place of the response, or null. */
    private ComparisonPane comparison;

    EndpointView(ApiSession session, Operation operation, HttpExecutor executor, OAuthTokens tokens, SettingService settingService,
                 Runnable onEditEnvironments) {
        this.session = session;
        this.operation = operation;
        this.executor = executor;
        this.tokens = tokens;
        this.settingService = settingService;
        this.onEditEnvironments = onEditEnvironments;
        response = new ResponsePane(settingService);
        result.setCenter(response);
        parameters = new ParameterForm(operation.parameters());
        body = operation.body() == null ? null
            : new BodyEditor(operation.body(), session.document().schemas(), settingService.isOn(SettingKey.BODY_AS_FORM));

        final var inputs = createRequestTabs();
        split.getItems().addAll(inputs, result);
        split.setOrientation(readOrientation());
        final var small = body == null && operation.parameters().size() < 4;
        split.setDividerPositions(split.getOrientation() == Orientation.VERTICAL && small ? 0.28 : 0.42);
        hideButton.setMinWidth(USE_PREF_SIZE);
        hideButton.setTooltip(new Tooltip("Gives the whole height to the response (F11)"));
        hideButton.selectedProperty().addListener((_, _, hidden) -> {
            if (hidden) {
                divider = split.getDividerPositions()[0];
                split.getItems().remove(inputs);
            } else {
                split.getItems().addFirst(inputs);
                split.setDividerPositions(divider);
            }
        });
        fillCompareMenu();
        session.environments().addListener((_, _, _) -> fillCompareMenu());
        setTop(createHeader());
        setCenter(split);
    }

    void send() {
        final var environment = session.environment();
        if (sending != null || !confirm(List.of(environment)) || !confirmServers(List.of(environment))) {
            return;
        }
        prepareAndRun(() -> {
            final var prepared = prepare(environment);
            start(List.of(prepared), () -> {
                final var request = authorize(prepared);
                final var received = executor.send(request);
                checkTokens(prepared, received);
                return new Sent(request, ResponseContent.of(received, ViewSettings.of(settingService)));
            }, sent -> {
                response.show(sent.request(), sent.content(), environment.name());
                keep(3L * sent.content().response().body().length);
            });
        });
    }

    /**
     * Shows the endpoint as the settings say now.
     */
    void applySettings() {
        final var orientation = readOrientation();
        if (split.getOrientation() != orientation) {
            split.setOrientation(orientation);
            split.setDividerPositions(0.42);
        }
        response.refresh();
        if (comparison != null) {
            comparison.refresh();
        }
    }

    private Orientation readOrientation() {
        return settingService.isOn(SettingKey.RESPONSE_ON_THE_RIGHT) ? Orientation.HORIZONTAL : Orientation.VERTICAL;
    }

    void toggleRequest() {
        hideButton.setSelected(!hideButton.isSelected());
    }

    void focusSearch() {
        if (comparison == null) {
            response.focusSearch();
        } else {
            comparison.focusSearch();
        }
    }

    /**
     * Sends the same request to the environment in use and to another one.
     */
    private void compareWith(Environment other) {
        final var environment = session.environment();
        if (sending != null || !confirm(List.of(environment, other)) || !confirmServers(List.of(environment, other))) {
            return;
        }
        prepareAndRun(() -> {
            final var prepared = List.of(prepare(environment), prepare(other));
            start(prepared, () -> {
                final var requests = List.of(authorize(prepared.getFirst()), authorize(prepared.getLast()));
                final var received = executor.sendAll(requests);
                checkTokens(prepared.getFirst(), received.getFirst());
                checkTokens(prepared.getLast(), received.getLast());
                final var settings = ViewSettings.of(settingService);
                final var first = new ComparisonPane.Side(environment.name(), requests.getFirst(), ResponseContent.of(received.getFirst(), settings));
                final var second = new ComparisonPane.Side(other.name(), requests.getLast(), ResponseContent.of(received.getLast(), settings));
                return ComparisonPane.Answers.of(first, second);
            }, answers -> {
                comparison = new ComparisonPane(answers, settingService);
                result.setCenter(comparison);
                keep(10L * answers.size());
            });
        });
    }

    /**
     * Asks before what may change the data of a production environment, or of two environments at once.
     */
    private boolean confirm(List<Environment> targets) {
        if (SAFE_METHODS.contains(operation.method()) || targets.size() == 1 && !targets.getFirst().production()) {
            return true;
        }
        final var servers = targets.stream()
            .map(target -> target.name() + (target.production() ? " (production)" : "") + " — " + target.server())
            .collect(Collectors.joining("\n"));
        final var alert = new Alert(Alert.AlertType.CONFIRMATION, servers);
        alert.initOwner(getScene().getWindow());
        alert.setHeaderText(operation.method() + " " + operation.path() + " may change data here. Send it?");
        return alert.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }

    /**
     * Asks before the secrets go to another server than the one they were entered for.
     */
    private boolean confirmServers(List<Environment> targets) {
        for (final var target : targets) {
            if (session.isServerChanged(target)) {
                final var alert = new Alert(Alert.AlertType.WARNING, "Now: " + target.server() + "\nBefore: " + session.secretsOf(target).origin(),
                    ButtonType.OK, ButtonType.CANCEL);
                alert.initOwner(getScene().getWindow());
                alert.setHeaderText("The server of " + target.name() + " changed since you entered its secrets. Send them to the new one?");
                if (alert.showAndWait().filter(ButtonType.OK::equals).isEmpty()) {
                    return false;
                }
                session.acceptServer(target);
            }
        }
        return true;
    }

    private Prepared prepare(Environment environment) {
        final var secrets = session.secretsOf(environment);
        final var filled = session.withSecrets(environment);
        final var ownHeaders = readHeaders();
        final var credentials = new HashMap<>(secrets.credentials());
        credentials.keySet().retainAll(operation.security());
        final var input = Variables.fill(new RequestInput(environment.server(), parameters.values(),
            body == null ? new RequestBody.None() : body.body(), ownHeaders, credentials), filled);
        // Tells what is missing before a token is asked for
        RequestBuilder.build(operation, session.document().securitySchemes(), input);

        final var logins = new HashMap<String, OAuthLogin>();
        // The header written by hand wins, so a token would not be used
        if (ownHeaders.stream().noneMatch(header -> "Authorization".equalsIgnoreCase(header.name()))) {
            session.document().securitySchemes().stream().map(SecurityScheme::name)
                .filter(name -> operation.security().contains(name) && secrets.logins().containsKey(name))
                .forEach(name -> logins.put(name, Variables.fill(secrets.logins().get(name), filled)));
        }
        return new Prepared(input, logins);
    }

    /**
     * Obtains the tokens which are missing. It may take as long as the user needs to log in.
     */
    private ApiRequest authorize(Prepared prepared) throws InterruptedException {
        final var input = prepared.input();
        final var credentials = new HashMap<>(input.credentials());
        for (final var login : prepared.logins().entrySet()) {
            credentials.put(login.getKey(), tokens.find(login.getValue()));
        }
        return RequestBuilder.build(operation, session.document().securitySchemes(),
            new RequestInput(input.server(), input.values(), input.body(), input.headers(), credentials));
    }

    private void checkTokens(Prepared prepared, ApiResponse received) {
        if (received.status() == 401) {
            prepared.logins().values().forEach(tokens::expire);
        }
    }

    private void prepareAndRun(Runnable action) {
        comparison = null;
        result.setCenter(response);
        session.responses().forget(this);
        try {
            action.run();
        } catch (ApiException | InvalidPathException exception) {
            response.showFailure(exception.getMessage());
        }
    }

    /**
     * Lets the answers of the other endpoints stay in memory only as long as the settings and the memory allow it.
     *
     * @param size about how many bytes this answer takes
     */
    private void keep(long size) {
        final var limit = settingService.isOn(SettingKey.KEEP_RESPONSES) ? Runtime.getRuntime().maxMemory() / 2 : 0;
        session.responses().keep(this, size, limit, this::release);
    }

    /**
     * Forgets the answer, because newer ones of other endpoints need its memory.
     */
    private void release() {
        comparison = null;
        result.setCenter(response);
        response.showMessage("This response was released, to make room for newer ones. Send again to see it.");
    }

    private <T> void start(List<Prepared> requests, Callable<T> work, Consumer<T> onResult) {
        sendButton.setDisable(true);
        compareButton.setDisable(true);
        final var inBrowser = requests.stream().flatMap(request -> request.logins().values().stream()).anyMatch(tokens::needsBrowser);
        response.showProgress(inBrowser ? "Log in with the browser, to obtain a token." : "", this::cancel);
        sending = Background.run(work, received -> {
            finish();
            onResult.accept(received);
        }, failure -> {
            finish();
            response.showFailure(failure);
        });
    }

    private void cancel() {
        sending.cancel();
        finish();
        response.showMessage("Cancelled. The server may have received the request.");
    }

    private void finish() {
        sending = null;
        sendButton.setDisable(false);
        compareButton.setDisable(false);
    }

    private void fillCompareMenu() {
        compareButton.getItems().setAll(session.others().stream().map(environment -> {
            final var item = new MenuItem(environment.name());
            item.setOnAction(_ -> compareWith(environment));
            return item;
        }).toList());
        final var edit = new MenuItem(session.others().isEmpty() ? "Add an environment…" : "Edit the environments…");
        edit.setOnAction(_ -> onEditEnvironments.run());
        compareButton.getItems().add(edit);
    }

    private List<Header> readHeaders() {
        return headers.getText().lines().filter(line -> !line.isBlank()).map(line -> {
            final var colon = line.indexOf(':');
            if (colon <= 0) {
                throw new ApiException("A header must look like Name: value, but this one does not: " + line.strip());
            }
            return new Header(line.substring(0, colon).strip(), line.substring(colon + 1).strip());
        }).toList();
    }

    private HBox createHeader() {
        final var path = Nodes.label(operation.path(), Styles.TITLE_4);
        final var description = operation.description().strip();
        final var summary = Nodes.label(operation.summary().isBlank() ? description.lines().findFirst().orElse("") : operation.summary(), "hint");
        summary.setMinWidth(0);
        if (!description.isEmpty()) {
            final var details = new Tooltip(description);
            details.setWrapText(true);
            details.setMaxWidth(600);
            summary.setTooltip(details);
        }
        sendButton.getStyleClass().add(Styles.ACCENT);
        sendButton.setMinWidth(90);
        compareButton.setMinWidth(USE_PREF_SIZE);
        sendButton.setOnAction(_ -> send());
        final var header = new HBox(12, Nodes.methodBadge(operation.method()), path, summary);
        if (operation.deprecated()) {
            header.getChildren().add(Nodes.badge("deprecated", "status", "status-4"));
        }
        header.getChildren().addAll(Nodes.space(), hideButton, compareButton, sendButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("toolbar");
        return header;
    }

    private TabPane createRequestTabs() {
        headers.setPromptText("X-Request-Id: 42\nOne header on each line. They win over those of the document.");
        headers.getStyleClass().add("code");
        final var tabs = new TabPane(new Tab("Request", createInputs()), new Tab("Headers", headers));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        return tabs;
    }

    private Node createInputs() {
        if (operation.parameters().isEmpty()) {
            return body == null ? new StackPane(Nodes.label("This endpoint needs nothing to be filled in.", "hint")) : body;
        }
        final var scroll = new ScrollPane(parameters);
        scroll.setFitToWidth(true);
        return body == null ? scroll : new SplitPane(scroll, body);
    }

    /**
     * What goes to an environment, except for the tokens which are obtained when it is sent.
     *
     * @param logins how to obtain them, by the name of the security scheme
     */
    private record Prepared(RequestInput input, Map<String, OAuthLogin> logins) {
    }

    private record Sent(ApiRequest request, ResponseContent content) {
    }

}
