package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonColumn;
import org.apiexplorer.json.JsonLocation;
import org.apiexplorer.json.JsonOrder;
import org.apiexplorer.json.JsonRecords;
import org.apiexplorer.json.JsonSearch;
import org.apiexplorer.json.JsonShape;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.IntNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * An answer to walk through: the parts of its model on the left, the records of the chosen part in the middle, and the
 * chosen record, whole, on the right.
 */
final class JsonExplorer extends BorderPane implements InnerModel.Owner {

    private static final int WIDTH_SAMPLE = 60;
    private static final int MAX_FACTS = 8;
    private static final double MIN_DETAILS_WIDTH = 250;
    private static final double MAX_FITTED_WIDTH = 1600;

    private final ViewSettings settings;
    private final JsonShape model;
    /** Whether the rows are read, filtered and sorted outside the thread of JavaFX. */
    private final boolean large;
    private final JsonOutline outline;
    private final HBox trail = new HBox();
    private final Label facts = Nodes.label("", "hint", "small");
    private final Label rowCount = Nodes.label("", "hint", "small");
    private final Hyperlink emptyColumns = new Hyperlink();
    private final Button backButton = new Button("←");
    private final ToggleButton groupButton = new ToggleButton("Group columns");
    private final ToggleButton detailsButton = new ToggleButton("Details");
    private final SplitPane split = new SplitPane();
    private final TableView<JsonLocation> table = new TableView<>();
    private final BorderPane middle = new BorderPane();
    private final BorderPane details = new BorderPane();
    private final ObservableList<JsonLocation> rows = FXCollections.observableArrayList();
    /** The paths of the models opened in their cells. */
    private final Set<String> open = new HashSet<>();
    private final Deque<Place> history = new ArrayDeque<>();

    private Place shown;
    /** All the rows of what is shown, before the search. */
    private JsonRecords records = JsonRecords.NONE;
    private Task<JsonRecords> loading;
    private Task<List<JsonLocation>> filling;
    private JsonTree recordTree;
    /** The row shown whole next to the table, or null. */
    private JsonLocation detailed;
    private JsonTree detailsTree;
    private JsonSearch search = JsonSearch.NONE;
    private double outlinePosition = 0.16;
    private double detailsPosition = 0.68;

    JsonExplorer(ResponseContent content, ViewSettings settings) {
        this.settings = settings;
        model = content.model();
        large = content.isLarge();
        outline = new JsonOutline(model, shape -> go(Place.of(shape)));
        table.setItems(rows);
        table.setSortPolicy(_ -> {
            // The table must first finish what it does with the click
            Platform.runLater(() -> fillRows(table.getSelectionModel().getSelectedItem()));
            return true;
        });
        table.getStyleClass().add(Styles.DENSE);
        table.setTableMenuButtonVisible(true);
        table.setRowFactory(_ -> createRow());
        table.getSelectionModel().selectedItemProperty().addListener((_, _, row) -> showDetails(row));
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && table.getSelectionModel().getSelectedItem() != null) {
                openRecord(table.getSelectionModel().getSelectedItem());
                event.consume();
            }
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.BACK_SPACE || event.isAltDown() && event.getCode() == KeyCode.LEFT) {
                goBack();
                event.consume();
            }
        });
        details.setMinWidth(MIN_DETAILS_WIDTH);
        setTop(createBar());
        setCenter(split);
        display(Place.of(model.findMain()), settings.groupColumns() == content.grouped() ? content.records() : null);
    }

    /**
     * What is shown first, read before the window needs it.
     */
    static JsonRecords readFirst(JsonShape model, boolean grouped) {
        final var first = Place.of(model.findMain());
        return first.isRecord() ? JsonRecords.NONE : JsonRecords.of(first.rows(), grouped);
    }

    @Override
    public boolean isOpen(JsonLocation location) {
        return open.contains(location.path());
    }

    @Override
    public void toggle(JsonLocation location) {
        final var path = location.path();
        if (!open.remove(path)) {
            open.add(path);
        }
        table.refresh();
        fitColumns();
    }

    @Override
    public void show(JsonLocation location) {
        go(new Place(location, null));
    }

    @Override
    public JsonSearch search() {
        return search;
    }

    void setSearch(JsonSearch search) {
        if (this.search == search) {
            return;
        }
        this.search = search;
        fillRows(null);
        updateHeaders(table.getColumns());
        if (recordTree != null) {
            recordTree.setSearch(search);
        }
    }

    /**
     * Goes to another of the rows left by the search.
     */
    void selectNext(boolean forward) {
        final var size = table.getItems().size();
        if (shown.isRecord() || size == 0) {
            return;
        }
        final var next = Math.floorMod(table.getSelectionModel().getSelectedIndex() + (forward ? 1 : -1), size);
        table.getSelectionModel().clearAndSelect(next);
        table.scrollTo(Math.max(0, next - 2));
    }

    private void go(Place place) {
        if (!place.isSameAs(shown)) {
            history.push(shown);
            display(place);
        }
    }

    private void goBack() {
        if (!history.isEmpty()) {
            display(history.pop());
        }
    }

    private void openRecord(JsonLocation row) {
        if (row.getNode().isContainer() && !row.getNode().isEmpty()) {
            show(row);
        }
    }

    private void display(Place place) {
        display(place, null);
    }

    /**
     * Shows another part of the answer.
     *
     * @param read its records, or null when they must be read
     */
    private void display(Place place, JsonRecords read) {
        shown = place;
        backButton.setDisable(history.isEmpty());
        outline.select(place.shape() == null ? model.find(place.location()) : place.shape());
        createTrail();
        recordTree = place.isRecord() ? JsonTree.ofRecord(place.location(), true, this::show) : null;
        if (recordTree != null) {
            recordTree.setSearch(search);
        }
        middle.setCenter(recordTree == null ? table : recordTree);
        Nodes.show(groupButton, recordTree == null);
        Nodes.show(detailsButton, recordTree == null);
        arrange();
        if (read == null) {
            load();
        } else {
            Background.cancel(loading);
            showRecords(read);
        }
    }

    /**
     * Reads the records of what is shown.
     */
    private void load() {
        Background.cancel(loading);
        Background.cancel(filling);
        final var place = shown;
        final var grouped = groupButton.isSelected();
        if (large) {
            table.getColumns().clear();
            rows.clear();
            table.setPlaceholder(new ProgressIndicator());
            rowCount.setText("Reading…");
        }
        loading = Background.compute(large, () -> place.isRecord() ? JsonRecords.NONE : JsonRecords.of(place.rows(), grouped),
            this::showRecords, rowCount::setText);
    }

    private void showRecords(JsonRecords read) {
        records = read;
        createColumns();
        fillRows(null);
        table.scrollTo(0);
        fitColumns();
    }

    private HBox createBar() {
        backButton.setTooltip(new Tooltip("Back (Backspace)"));
        backButton.setOnAction(_ -> goBack());
        groupButton.setTooltip(new Tooltip("Shows the objects inside the records as columns"));
        groupButton.setSelected(settings.groupColumns());
        groupButton.setOnAction(_ -> load());
        detailsButton.setTooltip(new Tooltip("Shows the whole chosen record next to the table"));
        detailsButton.setSelected(settings.details());
        detailsButton.setOnAction(_ -> arrange());
        List.of(backButton, groupButton, detailsButton).forEach(button -> {
            button.getStyleClass().add(Styles.SMALL);
            button.setMinWidth(USE_PREF_SIZE);
        });
        emptyColumns.setMinWidth(USE_PREF_SIZE);
        emptyColumns.setOnAction(_ -> {
            showAll(table.getColumns());
            Nodes.show(emptyColumns, false);
        });
        trail.setAlignment(Pos.CENTER_LEFT);
        trail.setMinWidth(USE_PREF_SIZE);
        facts.setMinWidth(0);
        rowCount.setMinWidth(USE_PREF_SIZE);
        final var bar = new HBox(10, backButton, trail, facts, Nodes.space(), rowCount, emptyColumns, groupButton, detailsButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("trail");
        return bar;
    }

    private void createTrail() {
        trail.getChildren().clear();
        if (shown.shape() != null) {
            shown.shape().trail().forEach(shape -> addTrailLink(shape.name(), Place.of(shape), shape == shown.shape()));
            trail.getChildren().add(Nodes.label("in all the records", "hint", "small"));
        } else {
            shown.location().trail().forEach(place ->
                addTrailLink(place.getParent() == null ? "" : place.label(), new Place(place, null), place == shown.location()));
        }
        facts.setText(describeAround());
    }

    private void addTrailLink(String name, Place place, boolean current) {
        final var label = name.isEmpty() ? "Response" : name;
        final var link = new Hyperlink(current ? label : label + "  ›");
        link.setDisable(current);
        link.setOnAction(_ -> go(place));
        trail.getChildren().add(link);
    }

    /**
     * The simple values next to a list, such as the page and the total.
     */
    private String describeAround() {
        final var parent = shown.location() == null || shown.isRecord() ? null : shown.location().getParent();
        if (parent == null || !parent.getNode().isObject()) {
            return "";
        }
        return parent.getNode().properties().stream().filter(property -> !property.getValue().isContainer()).limit(MAX_FACTS)
            .map(property -> property.getKey() + ": " + Json.preview(property.getValue())).collect(Collectors.joining("  ·  "));
    }

    /**
     * Puts in the table the rows which match, in the chosen order.
     *
     * @param selected the row to select again, or null for the first one
     */
    private void fillRows(JsonLocation selected) {
        Background.cancel(filling);
        if (shown.isRecord()) {
            rows.clear();
            rowCount.setText(shown.location().getNode().size() + " fields");
            return;
        }
        final var all = records.rows();
        final var searched = search;
        final var orders = table.getSortOrder().stream().filter(DataColumn.class::isInstance).map(DataColumn.class::cast).map(DataColumn::order).toList();
        filling = Background.compute(large, () -> JsonOrder.sort(searched.filterRows(all), orders), found -> {
            rows.setAll(found);
            rowCount.setText(found.size() == all.size() ? all.size() + " rows" : found.size() + " of " + all.size() + " rows");
            table.setPlaceholder(createPlaceholder());
            table.refresh();
            if (selected != null && found.contains(selected)) {
                table.getSelectionModel().select(selected);
            } else {
                table.getSelectionModel().selectFirst();
            }
            showDetails(table.getSelectionModel().getSelectedItem());
        }, rowCount::setText);
    }

    private Node createPlaceholder() {
        if (!search.isActive() || search.count() == 0) {
            return new Label(search.isActive() ? "No match" : "Nothing to show");
        }
        final var all = new Hyperlink("Search in the whole response");
        all.setOnAction(_ -> go(Place.of(model)));
        final var box = new VBox(6, new Label("No match here, but there are matches in other parts."), all);
        box.setAlignment(Pos.CENTER);
        return box;
    }

    private void showDetails(JsonLocation row) {
        if (row != null && row == detailed) {
            detailsTree.setSearch(search);
            return;
        }
        detailed = row;
        if (row == null) {
            details.setTop(null);
            details.setCenter(null);
            return;
        }
        detailsTree = JsonTree.ofRecord(row, false, this::show);
        detailsTree.setSearch(search);
        final var full = new Hyperlink("Open");
        full.setOnAction(_ -> openRecord(row));
        full.setMinWidth(USE_PREF_SIZE);
        Nodes.show(full, row.getNode().isContainer());
        final var title = new HBox(8, Nodes.label(row.path(), "parameter-name"), Nodes.space(), full);
        title.setAlignment(Pos.CENTER_LEFT);
        title.getStyleClass().add("details-title");
        details.setTop(title);
        details.setCenter(detailsTree);
    }

    /**
     * Puts next to the table only what is useful for what is shown.
     */
    private void arrange() {
        final var hasOutline = settings.outline() && !model.children().isEmpty();
        final var hasDetails = detailsButton.isSelected() && !shown.isRecord();
        final var panes = new ArrayList<Node>();
        if (hasOutline) {
            panes.add(outline);
        }
        panes.add(middle);
        if (hasDetails) {
            panes.add(details);
        }
        if (split.getItems().equals(panes)) {
            return;
        }
        final var positions = split.getDividerPositions();
        if (split.getItems().contains(outline)) {
            outlinePosition = positions[0];
        }
        if (split.getItems().contains(details)) {
            detailsPosition = positions[positions.length - 1];
        }
        split.getItems().setAll(panes);
        SplitPane.setResizableWithParent(outline, false);
        if (hasOutline) {
            split.setDividerPosition(0, outlinePosition);
        }
        if (hasDetails) {
            split.setDividerPosition(hasOutline ? 1 : 0, detailsPosition);
        }
    }

    private void createColumns() {
        table.getSortOrder().clear();
        table.getColumns().clear();
        Nodes.show(emptyColumns, false);
        if (shown.isRecord()) {
            return;
        }
        table.getColumns().add(createPlaceColumn());
        records.columns().forEach(column -> table.getColumns().add(createColumn(column, Function.identity())));
        if (records.mixed()) {
            table.getColumns().add(createValueColumn("Value", row -> row.getNode().isObject() ? null : row));
        }
        final var hidden = records.columns().stream().filter(JsonColumn::empty).count();
        emptyColumns.setText("Show " + hidden + (hidden == 1 ? " empty column" : " empty columns"));
        Nodes.show(emptyColumns, hidden > 0 && settings.hideEmptyColumns());
        updateHeaders(table.getColumns());
    }

    /**
     * The index in the list, or the whole path when the rows come from many lists.
     */
    private TableColumn<JsonLocation, JsonLocation> createPlaceColumn() {
        final var many = shown.shape() != null;
        final var column = new DataColumn(many ? "Path" : "#", row -> IntNode.valueOf(row.getIndex()));
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(_ -> new PlaceCell(many));
        // Only one list has an index for each of its rows
        column.setSortable(!many);
        column.setPrefWidth(many ? 150 : 50);
        return column;
    }

    private TableColumn<JsonLocation, JsonLocation> createColumn(JsonColumn column, Function<JsonLocation, JsonLocation> owner) {
        final Function<JsonLocation, JsonLocation> value = owner.andThen(place -> place == null ? null : place.child(column.name()));
        final TableColumn<JsonLocation, JsonLocation> created;
        if (column.children().isEmpty()) {
            created = createValueColumn(column.name(), value);
        } else {
            created = new TableColumn<>(column.name());
            column.children().forEach(child -> created.getColumns().add(createColumn(child, value)));
        }
        created.setVisible(!column.empty() || !settings.hideEmptyColumns());
        return created;
    }

    private TableColumn<JsonLocation, JsonLocation> createValueColumn(String title, Function<JsonLocation, JsonLocation> value) {
        final var column = new DataColumn(title, row -> {
            final var found = value.apply(row);
            return found == null ? null : found.getNode();
        });
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
        column.setCellFactory(_ -> new ValueCell());
        final var longest = records.rows().stream().limit(WIDTH_SAMPLE).map(value).mapToInt(location ->
            location == null ? 0 : Json.preview(location.getNode()).length() + (location.getNode().isContainer() ? 5 : 0)).max().orElse(0);
        // A little more than the title, for the arrow of the sort
        column.setPrefWidth(Math.clamp(Math.max(title.length() + 2, longest) * 7.4 + 22, 56, 320));
        return column;
    }

    private static void showAll(List<? extends TableColumn<JsonLocation, ?>> columns) {
        columns.forEach(column -> {
            column.setVisible(true);
            showAll(column.getColumns());
        });
    }

    private void updateHeaders(List<? extends TableColumn<JsonLocation, ?>> columns) {
        columns.forEach(column -> {
            column.getStyleClass().remove("match");
            if (search.matchesName(column.getText())) {
                column.getStyleClass().add("match");
            }
            updateHeaders(column.getColumns());
        });
    }

    /**
     * Makes room for the models which are open. The width of a model is known only after it is in the window.
     */
    private void fitColumns() {
        if (open.isEmpty()) {
            return;
        }
        Platform.runLater(() -> {
            table.applyCss();
            table.layout();
            for (final var node : table.lookupAll(".value-cell")) {
                if (node instanceof ValueCell cell && cell.getGraphic() != null && cell.getTableColumn() != null) {
                    final var width = Math.min(MAX_FITTED_WIDTH, cell.getGraphic().prefWidth(-1) + 24);
                    if (width > cell.getTableColumn().getWidth()) {
                        cell.getTableColumn().setPrefWidth(width);
                    }
                }
            }
        });
    }

    private TableRow<JsonLocation> createRow() {
        final var row = new TableRow<JsonLocation>();
        row.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && row.getItem() != null) {
                openRecord(row.getItem());
            }
        });
        return row;
    }

    /**
     * What is shown: either a place of the answer, or a part of the model which is in many places.
     *
     * @param location null for a part
     * @param shape    null for a place
     */
    private record Place(JsonLocation location, JsonShape shape) {

        private static Place of(JsonShape shape) {
            return shape.single().map(location -> new Place(location, null)).orElseGet(() -> new Place(null, shape));
        }

        /** Whether it is a single object, which is shown as a tree and not as a table. */
        private boolean isRecord() {
            return location != null && location.getNode().isObject();
        }

        private List<JsonLocation> rows() {
            if (location == null) {
                return shape.records();
            }
            return location.getNode().isArray() ? location.children() : List.of(location);
        }

        private boolean isSameAs(Place other) {
            return shape == other.shape && (location == null || other.location != null && location.path().equals(other.location.path()));
        }

    }

    /**
     * A column which knows how to sort the rows by itself.
     */
    private static final class DataColumn extends TableColumn<JsonLocation, JsonLocation> {

        private final Function<JsonLocation, JsonNode> value;

        private DataColumn(String title, Function<JsonLocation, JsonNode> value) {
            super(title);
            this.value = value;
        }

        private JsonOrder order() {
            return new JsonOrder(value, getSortType() == SortType.DESCENDING);
        }

    }

    private final class PlaceCell extends TableCell<JsonLocation, JsonLocation> {

        private final boolean whole;

        private PlaceCell(boolean whole) {
            this.whole = whole;
            getStyleClass().add("name-cell");
            JsonCells.addMenu(this, this::getItem, JsonExplorer.this::show);
        }

        @Override
        protected void updateItem(JsonLocation location, boolean empty) {
            super.updateItem(location, empty);
            if (empty || location == null) {
                JsonCells.clear(this);
            } else {
                JsonCells.showName(this, whole ? location.path().substring(1) : String.valueOf(location.getIndex()), JsonSearch.NONE);
            }
        }

    }

    private final class ValueCell extends TableCell<JsonLocation, JsonLocation> {

        private ValueCell() {
            getStyleClass().add("value-cell");
            JsonCells.addMenu(this, this::getItem, JsonExplorer.this::show);
        }

        @Override
        protected void updateItem(JsonLocation location, boolean empty) {
            super.updateItem(location, empty);
            if (empty || location == null) {
                JsonCells.clear(this);
                return;
            }
            JsonCells.showValue(this, location, search);
            if (location.getNode().isContainer() && !location.getNode().isEmpty()) {
                setText(null);
                setGraphic(new InnerModel(location, JsonExplorer.this));
            }
        }

    }

}
