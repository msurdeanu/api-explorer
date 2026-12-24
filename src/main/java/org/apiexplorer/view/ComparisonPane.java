package org.apiexplorer.view;

import javafx.animation.PauseTransition;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.http.ApiRequest;
import org.apiexplorer.http.ApiResponse;
import org.apiexplorer.json.Difference;
import org.apiexplorer.json.JsonDiff;
import org.apiexplorer.json.ListMatching;
import org.apiexplorer.service.SettingService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The answers of the same endpoint in two environments, and what is different between them.
 */
@Slf4j
final class ComparisonPane extends BorderPane {

    private static final Duration DELAY = Duration.millis(300);

    private final Side first;
    private final Side second;
    private final SettingService settingService;

    private final Label result = Nodes.label("", "parameter-name");
    private final CheckBox onlyDifferences = new CheckBox("Only differences");
    private final ComboBox<ListMatching> matching = new ComboBox<>();
    private final TextField ignored = new TextField();
    private final TextField search = new TextField();
    private final DifferenceTree tree;
    private final TabPane tabs = new TabPane();
    private final PauseTransition compareDelay = new PauseTransition(DELAY);
    private final PauseTransition searchDelay = new PauseTransition(DELAY);
    private final ResponsePane firstResponse;
    private final ResponsePane secondResponse;

    private Difference difference;
    private Task<Difference> comparing;
    private Task<Difference> filtering;

    ComparisonPane(Answers answers, SettingService settingService) {
        first = answers.first();
        second = answers.second();
        this.settingService = settingService;
        firstResponse = new ResponsePane(settingService);
        secondResponse = new ResponsePane(settingService);
        getStyleClass().add("response");
        tree = new DifferenceTree(first.name(), second.name(), this::ignore);
        firstResponse.show(first.request(), first.content(), first.name());
        secondResponse.show(second.request(), second.content(), second.name());

        createOptions(answers.identifiers());
        final var differences = new BorderPane(tree);
        differences.setTop(createBars());
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(new Tab("Differences", differences), new Tab(first.name(), firstResponse), new Tab(second.name(), secondResponse));
        setCenter(tabs);
        compare();
    }

    void refresh() {
        firstResponse.refresh();
        secondResponse.refresh();
    }

    void focusSearch() {
        switch (tabs.getSelectionModel().getSelectedIndex()) {
            case 1 -> firstResponse.focusSearch();
            case 2 -> secondResponse.focusSearch();
            default -> {
                search.requestFocus();
                search.selectAll();
            }
        }
    }

    /**
     * What can be done with the comparison, or with the answer of it which is shown.
     */
    List<Command> commands() {
        final var found = new ArrayList<Command>();
        switch (tabs.getSelectionModel().getSelectedIndex()) {
            case 1 -> found.addAll(firstResponse.commands());
            case 2 -> found.addAll(secondResponse.commands());
            default -> found.add(new Command(Command.RESPONSE, onlyDifferences.isSelected() ? "Show also what is the same" : "Show only the differences",
                onlyDifferences::fire));
        }
        tabs.getTabs().stream().filter(tab -> !tab.isSelected())
            .forEach(tab -> found.add(new Command(Command.RESPONSE, "Show " + tab.getText(), () -> tabs.getSelectionModel().select(tab))
                .withHint("Of the comparison")));
        return found;
    }

    private void createOptions(Set<String> identifiers) {
        onlyDifferences.setSelected(true);
        onlyDifferences.setOnAction(_ -> showDifference());
        matching.setConverter(new TextConverter<>(ComparisonPane::describe));
        matching.getItems().addAll(ListMatching.AUTOMATIC, ListMatching.POSITION);
        identifiers.forEach(name -> matching.getItems().add(ListMatching.by(name)));
        matching.setValue(ListMatching.AUTOMATIC);
        matching.setOnAction(_ -> compare());
        ignored.setText(settingService.get(SettingKey.IGNORED_FIELDS));
        ignored.setPromptText("timestamp, traceId");
        ignored.setPrefWidth(220);
        ignored.textProperty().addListener((_, _, _) -> compareDelay.playFromStart());
        compareDelay.setOnFinished(_ -> {
            try {
                settingService.set(SettingKey.IGNORED_FIELDS, ignored.getText().strip());
            } catch (ApiException exception) {
                // They still count for this comparison
                log.warn("The ignored fields could not be saved.", exception);
            }
            compare();
        });
        search.setPromptText("Search in the differences (Ctrl+F)");
        search.setPrefWidth(240);
        search.textProperty().addListener((_, _, _) -> searchDelay.playFromStart());
        searchDelay.setOnFinished(_ -> showDifference());
    }

    private VBox createBars() {
        final var summary = new HBox(10, Nodes.label(first.name(), "parameter-name"), createStatus(first.response()),
            Nodes.label("↔", "hint"), Nodes.label(second.name(), "parameter-name"), createStatus(second.response()), result);
        summary.setAlignment(Pos.CENTER_LEFT);
        final var options = new HBox(10, onlyDifferences, Nodes.label("Match lists by", "hint"), matching, Nodes.label("Ignore fields", "hint"), ignored,
            Nodes.space(), search);
        options.setAlignment(Pos.CENTER_LEFT);
        final var bars = new VBox(8, summary, options);
        bars.getStyleClass().add("response-bar");
        return bars;
    }

    private static HBox createStatus(ApiResponse response) {
        final var box = new HBox(8, Nodes.badge(response.statusText(), "status", "status-" + response.status() / 100),
            Nodes.label(response.duration().toMillis() + " ms", "hint"));
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private void compare() {
        Background.cancel(comparing);
        final var names = readIgnored();
        final var chosen = matching.getValue();
        comparing = Background.run(
            () -> JsonDiff.compare(first.response().comparableBody(), second.response().comparableBody(), names, chosen),
            compared -> {
                difference = compared;
                result.setText(summarize());
                showDifference();
            },
            result::setText);
    }

    private void showDifference() {
        if (difference == null) {
            return;
        }
        Background.cancel(filtering);
        final var compared = difference;
        final var only = onlyDifferences.isSelected();
        final var text = search.getText().strip();
        final var large = first.content().isLarge() || second.content().isLarge();
        filtering = Background.compute(large, () -> compared.filter(only, text), tree::show, result::setText);
    }

    private void ignore(String name) {
        final var names = new LinkedHashSet<>(readIgnored());
        names.add(name);
        ignored.setText(String.join(", ", names));
    }

    private Set<String> readIgnored() {
        return Arrays.stream(ignored.getText().split(",")).map(String::strip).filter(name -> !name.isEmpty())
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private String summarize() {
        final var parts = new ArrayList<String>();
        if (first.response().status() != second.response().status()) {
            parts.add("different statuses");
        }
        addCount(parts, difference.count(Difference.Kind.CHANGED), "changed");
        addCount(parts, difference.count(Difference.Kind.ONLY_FIRST), "only in " + first.name());
        addCount(parts, difference.count(Difference.Kind.ONLY_SECOND), "only in " + second.name());
        addCount(parts, difference.countReordered(), "in another order");
        final var left = readIgnored().isEmpty() ? "" : " (without the ignored fields)";
        return (parts.isEmpty() ? "The bodies are the same" : String.join(" · ", parts)) + left;
    }

    private static void addCount(List<String> parts, int count, String text) {
        if (count > 0) {
            parts.add(count + " " + text);
        }
    }

    private static String describe(ListMatching matching) {
        return switch (matching.mode()) {
            case AUTOMATIC -> "Automatic";
            case POSITION -> "Position";
            case PROPERTY -> matching.property();
        };
    }

    /**
     * What was sent to one of the environments, and its answer.
     */
    record Side(String name, ApiRequest request, ResponseContent content) {

        private ApiResponse response() {
            return content.response();
        }

    }

    /**
     * The two answers, with the properties which may identify the items of their lists.
     */
    record Answers(Side first, Side second, Set<String> identifiers) {

        static Answers of(Side first, Side second) {
            return new Answers(first, second, JsonDiff.findIdentifiers(first.response().comparableBody(), second.response().comparableBody()));
        }

        long size() {
            return (long) first.response().body().length + second.response().body().length;
        }

    }

}
