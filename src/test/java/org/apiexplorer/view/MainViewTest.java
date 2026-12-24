package org.apiexplorer.view;

import com.sun.net.httpserver.HttpServer;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.apiexplorer.domain.RequestValues;
import org.apiexplorer.domain.SavedValues;
import org.apiexplorer.http.BrowserLogin;
import org.apiexplorer.http.HttpClients;
import org.apiexplorer.http.HttpExecutor;
import org.apiexplorer.http.OAuthTokens;
import org.apiexplorer.openapi.DocumentLoader;
import org.apiexplorer.openapi.OpenApiParser;
import org.apiexplorer.service.ApiService;
import org.apiexplorer.service.FirstWorkspace;
import org.apiexplorer.service.SecretService;
import org.apiexplorer.service.SettingService;
import org.apiexplorer.service.WorkspaceService;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.EnvironmentFile;
import org.apiexplorer.storage.OldSettingsFile;
import org.apiexplorer.storage.SecretCipher;
import org.apiexplorer.storage.SecretsFile;
import org.apiexplorer.storage.SettingsFile;
import org.apiexplorer.storage.WorkspaceArchive;
import org.apiexplorer.storage.WorkspaceFiles;
import org.apiexplorer.storage.WorkspaceListFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tabs of the endpoints and the commands, in the whole window and with a real server.
 */
class MainViewTest {

    private static final String DOCUMENT = """
        {"openapi": "3.0.0", "info": {"title": "NAME"}, "servers": [{"url": "SERVER/dev"}, {"url": "SERVER/test"}], "paths": {
          "/orders": {"get": {"tags": ["orders"], "parameters": [{"name": "status", "in": "query", "schema": {"type": "string"}}]},
            "post": {"tags": ["orders"], "requestBody": {"content": {"application/json": {"schema": {"type": "object",
              "properties": {"city": {"type": "string", "example": "Cluj"}}}}}}}},
          "/orders/{id}": {"get": {"tags": ["orders"], "parameters": [
            {"name": "id", "in": "path", "required": true, "schema": {"type": "integer", "example": 7}}]}},
          "/files": {"post": {"tags": ["files"], "requestBody": {"content": {"multipart/form-data": {"schema": {"type": "object",
            "properties": {"note": {"type": "string"}, "scan": {"type": "string", "format": "binary"}}}}}}}},
          "/customers": {"get": {"tags": ["customers"]}}}}""";

    @TempDir
    private Path directory;
    private HttpServer server;
    private String address;
    private EndpointTree tree;
    private WorkspaceBar bar;
    private MainView view;

    @BeforeAll
    static void startJavaFx() {
        JavaFx.start();
    }

    @BeforeEach
    void openAnApi() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        address = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/", exchange -> {
            final var path = exchange.getRequestURI().toString();
            final var answer = path.endsWith(".json") ? DOCUMENT.replace("SERVER", address).replace("NAME", path.replaceAll("\\W|json", ""))
                : "[{\"asked\": \"" + path + "\"}]";
            final var body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        // An answer stays in memory only while it is seen
        Files.writeString(directory.resolve("settings.yaml"), "memory:\n  keep-responses: false\n");
        createView();
        JavaFx.waitFor(() -> !tree.isDisabled() && names("workspace").contains("Reload the files"));
        JavaFx.run(() -> bar.add(address + "/shop.json", ""));
        JavaFx.waitFor(() -> !tree.getRoot().getChildren().isEmpty());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void replacesOnlyWhatWasLookedAt() throws Exception {
        choose("GET /orders");
        choose("GET /customers");
        assertThat(tabs()).containsExactly("[/customers]");

        choose("GET /orders");
        write("PAID");
        choose("GET /customers");
        choose("GET /orders/{id}");
        assertThat(tabs()).containsExactly("/orders | [/orders/{id}]");

        // It is still there, as it was left
        choose("GET /orders");
        assertThat(tabs()).containsExactly("[/orders] | /orders/{id}");
        assertThat(JavaFx.call(() -> field().getText())).isEqualTo("PAID");
    }

    @Test
    void showsWhatWasSentInTheTitle() throws Exception {
        choose("GET /orders");
        write("PAID");
        send();
        assertThat(tabs()).containsExactly("[/orders?status=PAID]");

        choose("GET /orders/{id}");
        send();
        assertThat(tabs()).containsExactly("/orders?status=PAID | [/orders/7]");
        assertThat(selected()).isEqualTo("GET /orders/{id}");

        press(KeyCode.TAB, false);
        assertThat(tabs()).containsExactly("[/orders?status=PAID] | /orders/7");
        assertThat(selected()).isEqualTo("GET /orders");
        press(KeyCode.TAB, false);
        press(KeyCode.TAB, true);
        assertThat(tabs()).containsExactly("[/orders?status=PAID] | /orders/7");
    }

    @Test
    void keepsBothAnswersSideBySide() throws Exception {
        choose("GET /orders");
        write("PAID");
        send();
        runCommand("duplicate side");
        assertThat(tabs()).containsExactly("[/orders?status=PAID]", "[/orders?status=PAID]");
        assertThat(JavaFx.call(() -> field().getText())).isEqualTo("PAID");
        write("FAILED");
        send();
        assertThat(tabs()).containsExactly("[/orders?status=PAID]", "[/orders?status=FAILED]");
        assertThat(answers()).containsExactly("/dev/orders?status=PAID", "/dev/orders?status=FAILED");

        // The keys go to the other side
        press(KeyCode.F6, false);
        choose("GET /customers");
        assertThat(tabs()).containsExactly("/orders?status=PAID | [/customers]", "[/orders?status=FAILED]");
        send();
        // The one which was not seen is released
        choose("GET /orders");
        assertThat(answers()).containsExactly("/dev/orders?status=FAILED");

        runCommand("move tab");
        assertThat(tabs()).containsExactly("[/customers]", "/orders?status=FAILED | [/orders?status=PAID]");
        press(KeyCode.W, false);
        press(KeyCode.W, false);
        assertThat(tabs()).containsExactly("[/customers]");
        assertThat(selected()).isEqualTo("GET /customers");
    }

    @Test
    void leavesTheWholeWidthToTheTableSideBySide() throws Exception {
        choose("GET /customers");
        send();
        assertThat(JavaFx.call(() -> view.lookupAll(".details-title").size())).isEqualTo(1);

        runCommand("duplicate side");
        send();
        assertThat(JavaFx.call(() -> view.lookupAll(".details-title").size())).isZero();

        press(KeyCode.W, false);
        JavaFx.waitFor(() -> view.lookupAll(".details-title").size() == 1);
    }

    @Test
    void opensInMoreTabsFromTheList() throws Exception {
        choose("GET /customers");
        click("GET /orders", MouseButton.MIDDLE, false);
        click("GET /orders", MouseButton.PRIMARY, true);
        assertThat(tabs()).containsExactly("/customers | /orders | [/orders]");
        assertThat(selected()).isEqualTo("GET /orders");

        // The menu is about it, but it is not opened by the click
        click("GET /customers", MouseButton.SECONDARY, false);
        assertThat(tabs()).containsExactly("/customers | /orders | [/orders]");
        assertThat(selected()).isEqualTo("GET /orders");
    }

    @Test
    void bringsBackAClosedTab() throws Exception {
        choose("POST /orders");
        send();
        choose("GET /orders");
        write("PAID");
        press(KeyCode.W, false);
        assertThat(tabs()).containsExactly("[/orders]");
        assertThat(selected()).isEqualTo("POST /orders");
        press(KeyCode.W, false);
        assertThat(tabs()).isEmpty();
        assertThat(selected()).isNull();

        press(KeyCode.T, true);
        assertThat(selected()).isEqualTo("POST /orders");
        press(KeyCode.T, true);
        assertThat(selected()).isEqualTo("GET /orders");
        assertThat(JavaFx.call(() -> field().getText())).isEqualTo("PAID");
        assertThat(JavaFx.call(() -> names("reopen"))).isEmpty();

        // Also from the list
        press(KeyCode.W, false);
        choose("GET /orders");
        assertThat(JavaFx.call(() -> field().getText())).isEqualTo("PAID");
    }

    @Test
    void closesTheOtherTabs() throws Exception {
        choose("GET /customers");
        click("GET /orders", MouseButton.MIDDLE, false);
        runCommand("duplicate side");
        runCommand("close other");
        assertThat(JavaFx.call(() -> names("close other"))).as("There are none left").isEmpty();
        assertThat(tabs()).containsExactly("[/orders]");
    }

    @Test
    void keepsTheTabsOfEachApi() throws Exception {
        choose("GET /orders");
        send();
        JavaFx.run(() -> bar.add(address + "/bank.json", ""));
        JavaFx.waitFor(() -> tabs(view).isEmpty());
        assertThat(selected()).isNull();
        choose("GET /customers");

        runCommand("open shop");
        assertThat(tabs()).containsExactly("[/orders]");
        assertThat(selected()).isEqualTo("GET /orders");
        runCommand("open bank");
        assertThat(tabs()).containsExactly("[/customers]");
        assertThat(selected()).isEqualTo("GET /customers");
    }

    @Test
    void doesEverythingFromTheKeyboard() throws Exception {
        press(KeyCode.P, true);
        type("get customers");
        layout();
        assertThat(JavaFx.call(() -> {
            final Bounds place = view.lookup(".palette").localToScene(view.lookup(".palette").getLayoutBounds());
            return place.getMinY() > 0 && place.getMaxY() < 900 && Math.abs(place.getCenterX() - 700) < 1;
        })).as("In the middle, at the top").isTrue();
        pressIn(".palette .text-field", KeyCode.ENTER);
        assertThat(tabs()).containsExactly("[/customers]");
        send();
        assertThat(answers()).containsExactly("/dev/customers");

        final var other = JavaFx.call(() -> names("switch"));
        assertThat(other).hasSize(1);
        runCommand("switch");
        assertThat(JavaFx.call(() -> names("switch"))).hasSize(1).isNotEqualTo(other);
        send();
        assertThat(answers()).containsExactly("/test/customers");

        runCommand("add favorites");
        assertThat(JavaFx.call(() -> tree.getRoot().getChildren().getFirst().getValue().tag())).isEqualTo("Favorites");
        assertThat(JavaFx.call(() -> names("response"))).contains("Export the table…", "Filter the table", "Find with JSONPath", "Show Raw",
            "Copy the request as cURL", "Save the response…", "Search in the response");
        runCommand("show raw");
        runCommand("filter table");
        assertThat(JavaFx.call(() -> view.getScene().getFocusOwner() instanceof TextField field && field.getPromptText().startsWith("Filter"))).isTrue();
        press(KeyCode.K, false);
        assertThat(JavaFx.call(() -> view.getScene().getFocusOwner() instanceof TextField field && field.getPromptText().startsWith("Search endpoints")))
            .isTrue();
    }

    @Test
    void fillsInSavedValues() throws Exception {
        choose("GET /orders");
        write("{{state}}");
        save("Test client");
        write("PAID");
        save("Paid ones");
        assertThat(valuesMenu()).containsExactly("○ Paid ones ✓", "○ Test client", "Save the values…", "Rename", "Delete");
        final var folder = find("apis").resolve("values");
        assertThat(folder.resolve("test-client-get-orders.yaml")).content()
            .isEqualTo("name: Test client\nendpoint: GET /orders\nparameters:\n  query:\n    status: '{{state}}'\n");

        fire("Test client");
        assertThat(JavaFx.call(() -> field().getText())).isEqualTo("{{state}}");
        assertThat(valuesMenu()).contains("○ Test client ✓", "Put back what was there before");
        fire("Put back what was there before");
        assertThat(JavaFx.call(() -> field().getText())).isEqualTo("PAID");
        assertThat(valuesMenu()).doesNotContain("Put back what was there before");

        // From another endpoint, and with the keyboard
        choose("GET /customers");
        assertThat(valuesMenu()).containsExactly("Save the values…");
        runCommand("fill client");
        assertThat(selected()).isEqualTo("GET /orders");
        assertThat(JavaFx.call(() -> field().getText())).isEqualTo("{{state}}");

        // The same name again is the same file
        write("NEW");
        save("test CLIENT");
        assertThat(folder.resolve("test-client-get-orders.yaml")).content().contains("name: test CLIENT\n", "status: NEW\n");
        JavaFx.run(() -> valuesOf("Paid ones").ifPresent(saved -> menu().rename(saved, "All")));
        JavaFx.run(() -> valuesOf("test CLIENT").ifPresent(saved -> menu().delete(saved)));
        assertThat(valuesMenu()).startsWith("○ All").doesNotContain("○ test CLIENT");
        assertThat(folder).isDirectoryNotContaining("glob:**/test-client*").isDirectoryContaining("glob:**/paid-ones-get-orders.yaml");
    }

    @Test
    void fillsInABodyAsItIsShown() throws Exception {
        choose("POST /orders");
        assertThat(JavaFx.call(() -> find(side(), JsonForm.class).count())).isEqualTo(1);
        JavaFx.run(() -> find(find(side(), JsonForm.class).findFirst().orElseThrow(), TextField.class).findFirst().orElseThrow().setText("Iași"));
        save("Iași");
        runCommand("duplicate tab");
        JavaFx.run(() -> find(find(side(), JsonForm.class).findFirst().orElseThrow(), TextField.class).findFirst().orElseThrow().setText("Arad"));
        fire("Iași");

        assertThat(JavaFx.call(() -> find(find(side(), JsonForm.class).findFirst().orElseThrow(), TextField.class).findFirst().orElseThrow().getText()))
            .isEqualTo("Iași");
        assertThat(valuesMenu()).contains("○ Iași ✓");
        assertThat(find("apis").resolve("values").resolve("iasi-post-orders.yaml")).content().endsWith("body: |-\n  {\n    \"city\" : \"Iași\"\n  }\n");
    }

    @Test
    void doesNotChooseAFileForTheUser() throws Exception {
        choose("POST /files");
        final var fields = JavaFx.call(() -> find(side(), ParameterForm.class).flatMap(form -> find(form, TextField.class)).toList());
        JavaFx.run(() -> {
            fields.getFirst().setText("mine");
            fields.getLast().setText("scan.pdf");
        });
        save("Scan");
        assertThat(find("apis").resolve("values").resolve("scan-post-files.yaml")).content().contains("note: mine").doesNotContain("scan.pdf");

        // As somebody else could write it
        JavaFx.run(() -> {
            fields.forEach(field -> field.setText(""));
            menu().fill(new SavedValues("x", "X", "POST /files", new RequestValues(Map.of("form", Map.of("note", "yours", "scan", "secret.txt"),
                "query", Map.of("old", "1")), "", "{}")));
        });
        assertThat(JavaFx.call(() -> fields.stream().map(TextField::getText).toList())).containsExactly("yours", "");
        assertThat(JavaFx.call(() -> view.lookupAll(".notice").stream().filter(Labeled.class::isInstance).map(node -> ((Labeled) node).getText()).toList()))
            .anySatisfy(text -> assertThat(text).startsWith("The endpoint no longer has ").contains("scan (form)", "old (query)", "the body"));

        // A tab with a chosen file is not one which was only looked at
        JavaFx.run(() -> fields.getLast().setText("scan.pdf"));
        choose("GET /customers");
        assertThat(tabs()).containsExactly("/files | [/customers]");
    }

    @Test
    void showsAComparisonFromTheKeyboard() throws Exception {
        choose("GET /customers");
        runCommand("compare");
        JavaFx.waitFor(() -> names("show also").size() == 1);
        final var answers = JavaFx.call(() -> names("comparison"));
        assertThat(answers).hasSize(2);

        runCommand(answers.getLast());
        assertThat(JavaFx.call(() -> names("response"))).contains("Show Differences", answers.getFirst(), "Export the table…", "Show Tree");
        runCommand("show tree");
        assertThat(JavaFx.call(() -> names("response"))).contains("Expand all", "Show Table");
        runCommand("show differences");
        runCommand("show also");
        assertThat(JavaFx.call(() -> names("only"))).containsExactly("Show only the differences");
    }

    private void createView() throws Exception {
        final var data = new DataDirectory(directory);
        final var files = new WorkspaceFiles();
        final var settings = new SettingService(new SettingsFile(data));
        final var clients = new HttpClients(settings);
        final var loader = new DocumentLoader(clients, new OpenApiParser());
        final var executor = new HttpExecutor(clients);
        final var secrets = new SecretService(new SecretsFile(data, new SecretCipher()));
        final var first = new FirstWorkspace(files, new EnvironmentFile(data), new OldSettingsFile(data), loader);
        final var workspaces = new WorkspaceService(files, new WorkspaceListFile(data), new WorkspaceArchive(files), first, secrets, data);
        final var themes = new ThemeManager(settings);
        JavaFx.run(() -> {
            themes.applySaved();
            tree = new EndpointTree();
            bar = new WorkspaceBar(workspaces, new ApiService(loader, files, secrets), secrets);
            view = new MainView(executor, new OAuthTokens(executor, new BrowserLogin()), settings, tree, bar,
                new SettingsButton(settings, themes), "test");
            final var scene = new Scene(view, 1400, 900);
            scene.getStylesheets().add("/view/application.css");
        });
    }

    /**
     * Does what a frame of a real window does.
     */
    private void layout() throws Exception {
        JavaFx.run(() -> {
            view.applyCss();
            view.layout();
        });
    }

    private void choose(String key) throws Exception {
        JavaFx.run(() -> tree.getRoot().getChildren().stream().flatMap(group -> group.getChildren().stream())
            .filter(item -> item.getValue().operation().key().equals(key)).findFirst().ifPresent(tree.getSelectionModel()::select));
        layout();
    }

    private void click(String key, MouseButton button, boolean control) throws Exception {
        layout();
        JavaFx.run(() -> {
            final var cell = find(tree, TreeCell.class).filter(one -> one.getItem() instanceof EndpointTree.Entry entry
                && entry.operation() != null && entry.operation().key().equals(key)).findFirst().orElseThrow();
            Event.fireEvent(cell, new MouseEvent(MouseEvent.MOUSE_PRESSED, 1, 1, 1, 1, button, 1, false, control, false, false,
                button == MouseButton.PRIMARY, button == MouseButton.MIDDLE, button == MouseButton.SECONDARY, true, false, true, null));
        });
        layout();
    }

    private void send() throws Exception {
        press(KeyCode.ENTER, false);
        JavaFx.waitFor(() -> names("cancel the request").isEmpty() && !names("copy as curl").isEmpty());
        layout();
    }

    private void write(String text) throws Exception {
        JavaFx.run(() -> field().setText(text));
    }

    private void type(String text) throws Exception {
        JavaFx.run(() -> ((TextField) view.lookup(".palette .text-field")).setText(text));
    }

    /**
     * Presses a key together with Ctrl, unless it is one of the function keys.
     */
    private void press(KeyCode code, boolean shift) throws Exception {
        JavaFx.run(() -> Event.fireEvent(view, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, !code.isFunctionKey(), false, false)));
        layout();
    }

    private void pressIn(String selector, KeyCode code) throws Exception {
        JavaFx.run(() -> Event.fireEvent(view.lookup(selector), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
        layout();
    }

    private void runCommand(String text) throws Exception {
        press(KeyCode.P, true);
        type(text);
        pressIn(".palette .text-field", KeyCode.ENTER);
    }

    /**
     * The commands found for a text.
     */
    private List<String> names(String text) {
        final var palette = (CommandPalette) view.lookup(".palette-glass");
        palette.open();
        final var found = palette.find(text).stream().map(Command::name).toList();
        palette.close();
        return found;
    }

    private SavedValuesMenu menu() {
        return find(side(), SavedValuesMenu.class).findFirst().orElseThrow();
    }

    private Optional<SavedValues> valuesOf(String name) {
        return menu().find().stream().filter(saved -> saved.name().equals(name)).findFirst();
    }

    /**
     * Saves what is filled in, without the dialog which asks for the name.
     */
    private void save(String name) throws Exception {
        layout();
        JavaFx.run(() -> menu().save(name, menu().read().orElseThrow()));
    }

    private void fire(String item) throws Exception {
        JavaFx.run(() -> {
            Event.fireEvent(menu(), new Event(MenuButton.ON_SHOWING));
            menu().getItems().stream().filter(one -> item.equals(one.getText())).findFirst().orElseThrow().fire();
        });
        layout();
    }

    /**
     * What is in the menu of the saved values, with those which are filled in now.
     */
    private List<String> valuesMenu() throws Exception {
        layout();
        return JavaFx.call(() -> {
            Event.fireEvent(menu(), new Event(MenuButton.ON_SHOWING));
            return menu().getItems().stream().filter(item -> item.getText() != null)
                .map(item -> item instanceof RadioMenuItem choice ? "○ " + item.getText() + (choice.isSelected() ? " ✓" : "") : item.getText()).toList();
        });
    }

    /**
     * The folder of the only API.
     */
    private Path find(String apis) throws IOException {
        try (var found = Files.walk(directory)) {
            return found.filter(file -> file.endsWith("api.yaml") && file.getParent().getParent().endsWith(apis)).findFirst().orElseThrow().getParent();
        }
    }

    private String selected() throws Exception {
        return JavaFx.call(() -> tree.getSelectionModel().getSelectedItem() == null ? null
            : tree.getSelectionModel().getSelectedItem().getValue().operation().key());
    }

    /**
     * The first parameter of the endpoint in use.
     */
    private TextField field() {
        return find(side(), ParameterForm.class).flatMap(form -> find(form, TextField.class)).findFirst().orElseThrow();
    }

    /**
     * The side in use.
     */
    private TabPane side() {
        return sides(view).filter(side -> side.getPseudoClassStates().stream().noneMatch(state -> "inactive".equals(state.getPseudoClassName())))
            .findFirst().orElseThrow();
    }

    /**
     * The titles on each side, with the ones which are seen in brackets.
     */
    private List<String> tabs() throws Exception {
        return JavaFx.call(() -> tabs(view));
    }

    private static List<String> tabs(MainView view) {
        return sides(view).map(side -> String.join(" | ", side.getTabs().stream().map(tab -> tab.isSelected() ? "[" + tab.getText() + "]" : tab.getText())
            .toList())).toList();
    }

    private static Stream<TabPane> sides(MainView view) {
        return find(view, TabPane.class).filter(side -> side.getStyleClass().contains("endpoint-tabs"));
    }

    /**
     * What the server says it was asked for, in the answers which are seen.
     */
    private List<String> answers() throws Exception {
        return JavaFx.call(() -> sides(view).flatMap(side -> find(side, Labeled.class).map(Labeled::getText).filter(Objects::nonNull)
            .map(text -> text.replace("\"", "")).filter(text -> text.matches("/(dev|test)/.*")).distinct()).toList());
    }

    private static <T> Stream<T> find(Node root, Class<T> type) {
        final var here = type.isInstance(root) ? Stream.of(type.cast(root)) : Stream.<T>empty();
        return root instanceof Parent parent ? Stream.concat(here, parent.getChildrenUnmodifiable().stream().flatMap(child -> find(child, type))) : here;
    }

}
