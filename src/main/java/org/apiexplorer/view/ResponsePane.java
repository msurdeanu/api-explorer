package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.http.ApiRequest;
import org.apiexplorer.http.CurlFormatter;
import org.apiexplorer.http.Header;
import org.apiexplorer.json.JsonSearch;
import org.apiexplorer.service.SettingService;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * The answer of an endpoint: its status, and its body as a table, as a tree and as it was received.
 */
@Slf4j
final class ResponsePane extends BorderPane {

    private static final Duration SEARCH_DELAY = Duration.millis(200);
    private static final String TABLE = "Table";
    private static final String TREE = "Tree";
    private static final String RAW = "Raw";

    private final SettingService settingService;
    private final HBox summary = new HBox();
    private final TextField searchField = new TextField();
    private final Label searchCount = Nodes.label("", "hint", "small");
    private final Button expandButton = new Button("Expand all");
    private final Button collapseButton = new Button("Collapse");
    private final Button saveButton = new Button("Save…");
    private final TabPane tabs = new TabPane();
    private final PauseTransition searchDelay = new PauseTransition(SEARCH_DELAY);

    /** What is shown, or null when there is no response. */
    private ResponseContent content;
    private ApiRequest request;
    private String environment;
    private JsonExplorer table;
    private JsonTree tree;
    private RawText raw;
    /** The tab the user has chosen, which stays chosen for the next answer. */
    private String chosenTab = "";
    private final TableInput tableInput = new TableInput();
    private JsonSearch jsonSearch = JsonSearch.NONE;
    private Task<JsonSearch> searching;

    ResponsePane(SettingService settingService) {
        this.settingService = settingService;
        getStyleClass().add("response");
        searchField.setPromptText("Search in the response (Ctrl+F)");
        searchField.setPrefWidth(260);
        searchField.textProperty().addListener((_, _, _) -> searchDelay.playFromStart());
        searchField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                findNext(!event.isShiftDown());
            } else if (event.getCode() == KeyCode.ESCAPE) {
                searchField.clear();
            }
        });
        searchDelay.setOnFinished(_ -> search());
        expandButton.setOnAction(_ -> tree.expandAll());
        collapseButton.setOnAction(_ -> tree.collapseAll());
        // Their names are cut in a narrow window
        List.of(expandButton, collapseButton).forEach(button -> button.setTooltip(new Tooltip(button.getText())));
        saveButton.setOnAction(_ -> save());
        List.of(expandButton, collapseButton, saveButton).forEach(button -> button.getStyleClass().add(Styles.SMALL));

        saveButton.setMinWidth(USE_PREF_SIZE);
        searchField.setMinWidth(120);
        summary.setAlignment(Pos.CENTER_LEFT);
        summary.setSpacing(12);
        final var bar = new HBox(10, summary, Nodes.space(), expandButton, collapseButton, searchCount, searchField, saveButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("response-bar");
        setTop(bar);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getSelectionModel().selectedItemProperty().addListener((_, _, _) -> {
            updateBar();
            showSearch();
        });
        showStart();
    }

    void showStart() {
        showMessage("Press Send (Ctrl+Enter) to call the endpoint.");
    }

    void showMessage(String text) {
        reset();
        setCenter(new StackPane(Nodes.wrapped(text, "hint")));
    }

    void showFailure(String text) {
        reset();
        summary.getChildren().setAll(Nodes.badge("Failed", "status", "status-error"));
        setCenter(new StackPane(Nodes.wrapped(text, "failure")));
    }

    /**
     * @param hint what is waited for, or an empty text
     */
    void showProgress(String hint, Runnable onCancel) {
        reset();
        final var cancel = new Button("Cancel");
        cancel.setOnAction(_ -> onCancel.run());
        final var progress = new ProgressIndicator();
        progress.setMaxSize(36, 36);
        final var box = new VBox(12, progress, cancel);
        if (!hint.isEmpty()) {
            box.getChildren().add(1, Nodes.label(hint, "hint"));
        }
        box.setAlignment(Pos.CENTER);
        setCenter(box);
    }

    void show(ApiRequest sent, ResponseContent received, String environmentName) {
        final var previousTab = chosenTab;
        reset();
        content = received;
        request = sent;
        environment = environmentName;
        final var settings = ViewSettings.of(settingService);
        final var response = received.response();
        summary.getChildren().setAll(
            Nodes.badge(response.statusText(), "status", "status-" + response.status() / 100),
            Nodes.label(response.duration().toMillis() + " ms", "hint"),
            Nodes.label(formatSize(response.body().length), "hint"),
            Nodes.label(response.header("Content-Type"), "hint"),
            Nodes.label(environment, "hint"));
        // In a narrow window, the content type is cut first
        final var type = summary.getChildren().get(3);
        summary.getChildren().stream().filter(label -> label != type).map(Region.class::cast).forEach(label -> label.setMinWidth(USE_PREF_SIZE));

        final var created = createTabs(settings);
        tabs.getTabs().setAll(created);
        created.stream().filter(tab -> tabKey(tab).equals(previousTab)).findFirst().ifPresent(tabs.getSelectionModel()::select);
        chosenTab = previousTab;
        setCenter(tabs);
        search();
    }

    /**
     * Shows the same response again, after the settings are changed.
     */
    void refresh() {
        if (content != null) {
            show(request, content, environment);
        }
    }

    void focusSearch() {
        searchField.requestFocus();
        searchField.selectAll();
    }

    /**
     * What can be done with the response, or nothing while there is none.
     */
    List<Command> commands() {
        if (content == null) {
            return List.of();
        }
        final var found = new ArrayList<Command>();
        if (table != null) {
            // They are about the table, so it must be seen
            table.commands().forEach(command -> found.add(new Command(command.category(), command.name(), () -> {
                tabs.getSelectionModel().selectFirst();
                command.action().run();
            }).withHint(command.hint())));
        }
        if (TREE.equals(shownTab())) {
            found.add(new Command(Command.RESPONSE, "Expand all", expandButton::fire));
            found.add(new Command(Command.RESPONSE, "Collapse", collapseButton::fire));
        }
        tabs.getTabs().stream().filter(tab -> !tab.isSelected())
            .forEach(tab -> found.add(new Command(Command.RESPONSE, "Show " + tabKey(tab), () -> tabs.getSelectionModel().select(tab))));
        final var sent = request;
        found.add(new Command(Command.RESPONSE, "Copy the request as cURL", () -> Nodes.copy(CurlFormatter.format(sent))));
        if (content.response().body().length > 0) {
            found.add(new Command(Command.RESPONSE, "Save the response…", this::save).withHint("As it was received"));
        }
        return found;
    }

    private List<Tab> createTabs(ViewSettings settings) {
        final var response = content.response();
        final var created = new ArrayList<Tab>();
        final var json = content.model() != null;
        if (json && settings.table()) {
            table = new JsonExplorer(content, settings, tableInput);
            // From the beginning, so that nothing flickers
            table.fit(getWidth());
            created.add(new Tab(TABLE, table));
        }
        if (json && settings.tree()) {
            tree = JsonTree.ofAnswer(response.json(), table == null ? null : location -> {
                table.show(location);
                tabs.getSelectionModel().selectFirst();
            });
            created.add(new Tab(TREE, tree));
        }
        if (!json || settings.raw()) {
            created.add(createBodyTab());
        }
        if (settings.headers()) {
            created.add(new Tab("Headers (" + response.headers().size() + ")", createHeaderTable(response.headers())));
        }
        if (settings.request()) {
            created.add(new Tab("Request", createRequestText(request)));
        }
        return created;
    }

    private void reset() {
        Background.cancel(searching);
        content = null;
        request = null;
        table = null;
        tree = null;
        raw = null;
        jsonSearch = JsonSearch.NONE;
        summary.getChildren().clear();
        tabs.getTabs().clear();
        updateBar();
    }

    private void updateBar() {
        final var title = shownTab();
        if (!title.isEmpty()) {
            chosenTab = title;
        }
        Nodes.show(expandButton, TREE.equals(title));
        Nodes.show(collapseButton, TREE.equals(title));
        Nodes.show(saveButton, content != null && content.response().body().length > 0);
        searchField.setDisable(table == null && tree == null && raw == null);
        updateCount();
    }

    private String shownTab() {
        final var selected = tabs.getSelectionModel().getSelectedItem();
        return selected == null ? "" : tabKey(selected);
    }

    /**
     * The title without the number of the headers, which is not the same in every answer.
     */
    private static String tabKey(Tab tab) {
        return tab.getText().replaceFirst(" \\(.*", "");
    }

    private Tab createBodyTab() {
        final var response = content.response();
        if (response.isImage()) {
            return new Tab("Image", new ScrollPane(new ImageView(new Image(new ByteArrayInputStream(response.body())))));
        }
        if (response.json() == null && response.text().isEmpty()) {
            return new Tab(RAW, new StackPane(Nodes.label(response.body().length == 0
                ? "The response has no body." : "The response is a binary file. Use Save to keep it.", "hint")));
        }
        raw = new RawText(response, content.isLarge(), this::updateCount);
        return new Tab(RAW, raw);
    }

    private void search() {
        Background.cancel(searching);
        if (table == null && tree == null) {
            showSearch();
            return;
        }
        final var text = searchField.getText();
        if (isRawShown()) {
            // It has its own search, which does not have to wait for the one of the table
            showSearch();
        }
        final var json = content.response().json();
        final var large = content.isLarge() && !text.isBlank();
        if (large) {
            searchCount.setText("Searching…");
        }
        searching = Background.compute(large, () -> JsonSearch.of(json, text), found -> {
            jsonSearch = found;
            showSearch();
        }, searchCount::setText);
    }

    /**
     * Shows the matches in the chosen tab. The others get them when they are opened.
     */
    private void showSearch() {
        final var shown = shownTab();
        if (table != null && TABLE.equals(shown)) {
            table.setSearch(jsonSearch);
        } else if (tree != null && TREE.equals(shown)) {
            tree.setSearch(jsonSearch);
        } else if (isRawShown()) {
            raw.open(searchField.getText().strip().toLowerCase(Locale.ROOT));
        }
        updateCount();
    }

    private void updateCount() {
        if (searchField.getText().isBlank() || searchField.isDisabled()) {
            searchCount.setText("");
            return;
        }
        final var count = isRawShown() || table == null && tree == null ? raw.count() : jsonSearch.count();
        searchCount.setText(count < 0 ? "Searching…" : count == 0 ? "No match" : count == 1 ? "1 match" : count + " matches");
    }

    private boolean isRawShown() {
        return raw != null && RAW.equals(shownTab());
    }

    private void findNext(boolean forward) {
        if (isRawShown()) {
            raw.selectNext(forward);
        } else if (table != null && TABLE.equals(shownTab())) {
            table.selectNext(forward);
        }
    }

    private void save() {
        final var saved = content;
        final var response = saved.response();
        final var chooser = new FileChooser();
        final var type = response.contentType().replaceFirst(";.*", "").strip();
        final var extension = response.json() != null ? "json" : type.contains("/") && !"application/octet-stream".equals(type)
            ? type.substring(type.indexOf('/') + 1).replaceFirst(".*\\+", "").replace("plain", "txt") : "bin";
        chooser.setInitialFileName("response." + extension);
        final var file = chooser.showSaveDialog(getScene().getWindow());
        if (file == null) {
            return;
        }
        Background.run(() -> {
            try {
                return Files.write(file.toPath(), response.body());
            } catch (IOException exception) {
                throw new ApiException("Could not be saved: " + exception.getMessage(), exception);
            }
        }, _ -> { }, failure -> {
            log.warn("The response was not saved in {}. {}", file, failure);
            if (content == saved) {
                summary.getChildren().add(Nodes.label(failure, "failure"));
            }
        });
    }

    private static Node createRequestText(ApiRequest request) {
        final var text = new TextArea(CurlFormatter.format(request));
        text.setEditable(false);
        text.setWrapText(true);
        text.getStyleClass().add("code");
        final var copy = new Button("Copy as cURL");
        copy.getStyleClass().add(Styles.SMALL);
        copy.setOnAction(_ -> Nodes.copy(text.getText()));
        final var bar = new HBox(10, copy, Nodes.label("With the credentials in it. The quotes are those of Bash.", "hint", "small"));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("body-bar");
        final var pane = new BorderPane(text);
        pane.setTop(bar);
        return pane;
    }

    private static TableView<Header> createHeaderTable(List<Header> headers) {
        final var table = new TableView<Header>();
        table.getColumns().add(createHeaderColumn("Name", 260, Header::name));
        table.getColumns().add(createHeaderColumn("Value", 760, Header::value));
        table.getItems().setAll(headers);
        return table;
    }

    private static TableColumn<Header, String> createHeaderColumn(String title, double width, Function<Header, String> value) {
        final var column = new TableColumn<Header, String>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        return bytes < 1024 * 1024 ? String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0) : String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024);
    }

}
