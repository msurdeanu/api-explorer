package org.apiexplorer.view;

import javafx.concurrent.Task;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import org.apiexplorer.json.JsonFilter;
import org.apiexplorer.json.JsonSummary;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the values of a column have in common, next to its title. A click on a value filters the table by it.
 */
final class SummaryPopup extends Popup {

    private static final double WIDTH = 340;
    private static final double MAX_LIST_HEIGHT = 260;
    private static final double MAX_VALUE_WIDTH = 210;

    private final String column;
    private final String scope;
    private final Consumer<String> onFilter;
    private final VBox content = new VBox(8);
    private Task<JsonSummary> reading;

    /**
     * @param column   the name of the column in a filter
     * @param scope    which rows are summed up
     * @param onFilter gets the condition for the chosen value
     */
    SummaryPopup(String column, String scope, Consumer<String> onFilter) {
        this.column = column;
        this.scope = scope;
        this.onFilter = onFilter;
        content.getStyleClass().add("summary");
        content.setPrefWidth(WIDTH);
        getContent().add(content);
        setAutoHide(true);
        setOnHidden(_ -> Background.cancel(reading));
    }

    /**
     * @param title the title of the column, under which it opens
     * @param large whether it takes so long that the window would freeze
     */
    void open(Node title, boolean large, Supplier<JsonSummary> summary) {
        fill(Nodes.label("Reading…", "hint"));
        reading = Background.compute(large, summary, this::showSummary, failure -> fill(Nodes.wrapped(failure, "failure")));
        final var place = title.localToScreen(title.getBoundsInLocal());
        show(title, place.getMinX(), place.getMaxY());
    }

    private void fill(Node... nodes) {
        content.getChildren().setAll(createTitle(), Nodes.label(scope, "hint", "small"));
        content.getChildren().addAll(nodes);
    }

    private Label createTitle() {
        final var title = Nodes.label(column, "parameter-name");
        title.setTooltip(new Tooltip(column));
        return title;
    }

    private void showSummary(JsonSummary summary) {
        fill(createFacts(summary));
        addHints(summary);
        final var repeated = summary.distinct() > 0 && summary.frequent().getFirst().rows() > 1;
        if (!repeated && summary.distinct() > 1) {
            addHint("No value is repeated.");
        }
        // The first ones of those which are all different say nothing
        if (repeated || summary.distinct() > 0 && summary.distinct() == summary.frequent().size()) {
            addFrequent(summary);
        }
    }

    private Node createFacts(JsonSummary summary) {
        final var facts = new GridPane(16, 4);
        final var empty = summary.empty() == 0 ? "" : "  (" + percent(summary.empty(), summary.rows()) + ")";
        addRow(facts, "Empty", empty.isEmpty() ? new Label("0") : createLink("", summary.empty() + empty));
        if (summary.distinct() > 0 || !summary.objects()) {
            addRow(facts, "Distinct values", new Label(String.valueOf(summary.distinct())));
        }
        if (!summary.minimum().isEmpty()) {
            addRow(facts, "Minimum", createLink(summary.minimum(), summary.minimum()));
            addRow(facts, "Maximum", createLink(summary.maximum(), summary.maximum()));
        }
        return facts;
    }

    private void addHints(JsonSummary summary) {
        if (summary.notNumbers() > 0) {
            addHint(summary.notNumbers() + (summary.notNumbers() == 1 ? " row has" : " rows have") + " a value which is not a number.");
        }
        if (summary.objects()) {
            addHint("The objects are not looked into. Open the list as a table (⤢) for a summary of its own columns.");
        }
    }

    private void addFrequent(JsonSummary summary) {
        final var shown = summary.frequent().size();
        final var values = new GridPane(16, 2);
        summary.frequent().forEach(frequent -> {
            final var count = Nodes.badge(String.valueOf(frequent.rows()));
            final var share = Nodes.badge(percent(frequent.rows(), summary.rows()), "hint", "small");
            GridPane.setHalignment(count, HPos.RIGHT);
            GridPane.setHalignment(share, HPos.RIGHT);
            values.addRow(values.getRowCount(), createLink(frequent.value(), frequent.value()), count, share);
        });
        final var scroll = new ScrollPane(values);
        scroll.setMaxHeight(MAX_LIST_HEIGHT);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        content.getChildren().addAll(Nodes.label(shown < summary.distinct() ? "The " + shown + " most frequent values" : "In how many rows", "hint", "small"),
            scroll);
    }

    private void addHint(String text) {
        content.getChildren().add(Nodes.wrapped(text, "hint", "small"));
    }

    private static void addRow(GridPane pane, String name, Node value) {
        pane.addRow(pane.getRowCount(), Nodes.badge(name, "hint"), value);
    }

    /**
     * What filters by a value, or only its text when a filter cannot have it.
     *
     * @param value an empty text for the rows without a value
     */
    private Node createLink(String value, String text) {
        if (!FilterBar.canWrite(value)) {
            final var label = new Label(JsonCells.oneLine(text));
            label.setMaxWidth(MAX_VALUE_WIDTH);
            label.setTooltip(JsonCells.createTooltip(text));
            return label;
        }
        final var condition = JsonFilter.write(column, true, value);
        final var link = new Hyperlink(text);
        link.setMnemonicParsing(false);
        link.setMaxWidth(MAX_VALUE_WIDTH);
        link.setTooltip(new Tooltip("Keep only " + condition));
        link.setAlignment(Pos.CENTER_LEFT);
        link.setOnAction(_ -> {
            hide();
            onFilter.accept(condition);
        });
        return link;
    }

    private static String percent(int part, int all) {
        final var share = part * 100.0 / all;
        return (share < 1 ? "<1" : share > 99 && part < all ? ">99" : String.valueOf(Math.round(share))) + "%";
    }

}
