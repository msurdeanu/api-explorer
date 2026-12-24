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
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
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
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.export.ExportTable;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonColumn;
import org.apiexplorer.json.JsonFilter;
import org.apiexplorer.json.JsonLocation;
import org.apiexplorer.json.JsonOrder;
import org.apiexplorer.json.JsonPath;
import org.apiexplorer.json.JsonRecords;
import org.apiexplorer.json.JsonSearch;
import org.apiexplorer.json.JsonShape;
import org.apiexplorer.json.JsonSummary;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.IntNode;
import tools.jackson.databind.node.StringNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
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
    /** In a narrower bar, the buttons have shorter names. */
    private static final double MIN_BAR_WIDTH = 700;
    /** When it is narrower, as with two endpoints side by side, the whole width is for the table. */
    private static final double MIN_WIDTH_WITH_PARTS = 600;
    private static final double MAX_FITTED_WIDTH = 1600;
    /** The window would freeze with thousands of them, for instance when the records have names of their own. */
    private static final int MAX_COLUMNS = 200;

    private final ViewSettings settings;
    private final JsonShape model;
    /** Whether the rows are read, filtered and sorted outside the thread of JavaFX. */
    private final boolean large;
    private final JsonOutline outline;
    private final HBox trail = new HBox();
    private final Label facts = Nodes.label("", "hint", "small");
    private final Label rowCount = Nodes.label("", "hint", "small");
    private final Label columnCount = Nodes.label("", "hint", "small");
    private final Hyperlink emptyColumns = new Hyperlink();
    private final Button backButton = new Button("←");
    private final ToggleButton findButton = new ToggleButton("JSONPath");
    private final ToggleButton groupButton = new ToggleButton();
    private final ToggleButton detailsButton = new ToggleButton("Details");
    private final FilterBar filterBar = new FilterBar(this::applyFilter);
    private final PathBar pathBar;
    private final ExportBar exportBar = new ExportBar(this::exportName, this::createExport);
    private final SplitPane split = new SplitPane();
    private final TableView<JsonLocation> table = new TableView<>();
    private final BorderPane middle = new BorderPane();
    private final BorderPane details = new BorderPane();
    private final ObservableList<JsonLocation> rows = FXCollections.observableArrayList();
    /** The paths of the models opened in their cells. */
    private final Set<String> open = new HashSet<>();
    private final Deque<Place> history = new ArrayDeque<>();
    private final TableInput input;

    private Place shown;
    /** All the rows of what is shown, before the search and the filter. */
    private JsonRecords records = JsonRecords.NONE;
    private Task<JsonRecords> loading;
    private Task<List<JsonLocation>> filling;
    private Task<List<JsonLocation>> finding;
    private JsonTree recordTree;
    /** The row shown whole next to the table, or null. */
    private JsonLocation detailed;
    private JsonTree detailsTree;
    private JsonSearch search = JsonSearch.NONE;
    private JsonFilter filter = JsonFilter.NONE;
    private boolean narrow;
    /** Whether the parts were placed while it was narrow. Then where they end says nothing about a usual width. */
    private boolean arrangedNarrow;
    /** Whether the details come back when there is room for them again. */
    private boolean detailsWaiting;
    private double outlinePosition = 0.16;
    private double detailsPosition = 0.68;

    JsonExplorer(ResponseContent content, ViewSettings settings, TableInput input) {
        this.settings = settings;
        this.input = input;
        pathBar = new PathBar(input::setExpression, this::find);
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
        middle.setTop(filterBar);
        details.setMinWidth(MIN_DETAILS_WIDTH);
        pathBar.show(input.getExpression());
        Nodes.show(pathBar, input.isFinding());
        setTop(new VBox(createBar(), pathBar));
        setCenter(split);
        // Not while the window is being laid out, because the parts would keep the sizes they had before
        widthProperty().addListener((_, _, _) -> Platform.runLater(() -> fit(getWidth())));
        display(Place.of(model.findMain()), settings.groupColumns() == content.grouped() ? content.records() : null);
        if (input.isFinding() && input.isFound()) {
            find(input.getExpression());
        }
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
        go(Place.at(location));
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
     * What can be done with the table.
     */
    List<Command> commands() {
        final var found = new ArrayList<Command>();
        if (!shown.isRecord()) {
            found.add(new Command(Command.RESPONSE, "Export the table…", exportBar::start).withHint("For Excel or as CSV"));
            found.add(new Command(Command.RESPONSE, "Filter the table", filterBar::start).withHint("status = FAILED, total > 100"));
            found.add(new Command(Command.RESPONSE, detailsButton.isSelected() ? "Hide the details" : "Show the details", detailsButton::fire)
                .withHint("The whole chosen record"));
            found.add(new Command(Command.RESPONSE, groupButton.isSelected() ? "Do not group the columns" : "Group the columns", groupButton::fire));
        }
        found.add(new Command(Command.RESPONSE, "Find with JSONPath", () -> {
            if (!findButton.isSelected()) {
                findButton.fire();
            }
            pathBar.start("");
        }).withHint("$.items[?@.total > 100]"));
        return found;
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

    /**
     * Opens or closes the field of the JSONPath. What it has found is left together with it.
     */
    private void toggleFinding() {
        final var opened = findButton.isSelected();
        input.setFound(false);
        showPathBar(opened);
        if (opened) {
            pathBar.start(shown.location() == null || shown.location().getNode().isArray() ? shownPath() : shown.location().path());
        } else {
            leaveFound();
        }
    }

    private void showPathBar(boolean visible) {
        input.setFinding(visible);
        findButton.setSelected(visible);
        Nodes.show(pathBar, visible);
    }

    private String shownPath() {
        return shown.found() == null ? shownShape().path() : shown.found().expression();
    }

    /**
     * Shows what an expression finds in the whole answer.
     */
    private void find(String text) {
        Background.cancel(finding);
        if (text.isBlank()) {
            input.setFound(false);
            pathBar.showNotice("", false);
            leaveFound();
            return;
        }
        input.setFound(true);
        final JsonPath expression;
        try {
            expression = JsonPath.parse(text);
        } catch (ApiException exception) {
            pathBar.showNotice(exception.getMessage(), true);
            return;
        }
        pathBar.showNotice("Searching…", false);
        // Even in a small answer, a regular expression may take long
        finding = Background.run(() -> expression.find(model.single().orElseThrow()), places -> {
            pathBar.showNotice("", false);
            // An object or a list which is asked for by its path is opened, as with a click on it
            final var opened = expression.isSingle() && places.size() == 1 && places.getFirst().getNode().isContainer();
            go(opened ? Place.at(places.getFirst()) : new Place(null, null, new Found(text, places)));
        }, failure -> pathBar.showNotice(failure, true));
    }

    /**
     * Goes back to what was shown before the results of the expressions.
     */
    private void leaveFound() {
        if (shown.found() == null) {
            Background.cancel(finding);
            pathBar.showNotice("", false);
            return;
        }
        // The first place in the history is always a part of the answer
        var place = history.pop();
        while (place.found() != null) {
            place = history.pop();
        }
        display(place);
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
        Background.cancel(finding);
        pathBar.showNotice("", false);
        backButton.setDisable(history.isEmpty());
        outline.select(place.found() == null ? shownShape() : null);
        if (place.found() != null) {
            // Also when it is opened again with the back button
            pathBar.show(place.found().expression());
            showPathBar(true);
        }
        filterBar.show(input.getFilters().getOrDefault(filterKey(), ""));
        filterBar.showProblem("");
        createTrail();
        recordTree = place.isRecord() ? JsonTree.ofRecord(place.location(), true, this::show) : null;
        if (recordTree != null) {
            recordTree.setSearch(search);
        }
        middle.setCenter(recordTree == null ? table : recordTree);
        Nodes.show(filterBar, recordTree == null);
        Nodes.show(exportBar, recordTree == null);
        exportBar.clear();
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
            records = JsonRecords.NONE;
            table.getColumns().clear();
            rows.clear();
            table.setPlaceholder(new ProgressIndicator());
            rowCount.setText("Reading…");
        }
        loading = Background.compute(large, () -> place.isRecord() ? JsonRecords.NONE : JsonRecords.of(place.rows(), grouped),
            this::showRecords, this::showFailure);
    }

    private void showFailure(String failure) {
        rowCount.setText("");
        table.setPlaceholder(Nodes.wrapped(failure, "failure"));
    }

    private void showRecords(JsonRecords read) {
        records = read;
        createColumns();
        readFilter();
        fillRows(null);
        table.scrollTo(0);
        fitColumns();
    }

    private JsonShape shownShape() {
        return shown.shape() == null ? model.find(shown.location()) : shown.shape();
    }

    private List<String> filterKey() {
        return shown.found() != null ? List.of(shown.found().expression()) : shownShape().trail().stream().map(JsonShape::name).toList();
    }

    /**
     * Uses what the user has written in the filter.
     */
    private void applyFilter() {
        if (filterBar.text().isBlank()) {
            input.getFilters().remove(filterKey());
        } else {
            input.getFilters().put(filterKey(), filterBar.text());
        }
        readFilter();
        if (loading == null || loading.isDone()) {
            fillRows(table.getSelectionModel().getSelectedItem());
        }
    }

    private void readFilter() {
        filter = JsonFilter.of(filterBar.text(), records);
        filterBar.showProblem(filter.problem());
    }

    private String exportName() {
        return shown.found() == null ? shownShape().name() : "jsonpath";
    }

    /**
     * The table as it is shown: the visible columns, in their order, and the rows left by the search and the filter.
     */
    private ExportTable createExport() {
        // The index in a single list says nothing outside of it
        final var columns = table.getVisibleLeafColumns().stream().map(column -> column instanceof DataColumn data ? data : null)
            .filter(Objects::nonNull).filter(column -> !column.path.isEmpty() || shown.location() == null).toList();
        return new ExportTable(columns.stream().map(column -> column.path.isEmpty() ? column.getText() : column.path).toList(), List.copyOf(rows), row -> {
            // A row of a big answer is read again each time, so it is read once for all its columns
            final var read = JsonLocation.root(row.getNode());
            return columns.stream().map(column -> column.path.isEmpty() ? StringNode.valueOf(PlaceCell.describe(row)) : column.value.apply(read)).toList();
        });
    }

    private HBox createBar() {
        backButton.setTooltip(new Tooltip("Back (Backspace)"));
        backButton.setOnAction(_ -> goBack());
        groupButton.setTooltip(new Tooltip("Shows the objects inside the records as columns"));
        groupButton.setSelected(settings.groupColumns());
        groupButton.setOnAction(_ -> load());
        findButton.setTooltip(new Tooltip("Finds values anywhere in the response, with an expression such as $.items[*].id"));
        findButton.setSelected(input.isFinding());
        findButton.setOnAction(_ -> toggleFinding());
        detailsButton.setTooltip(new Tooltip("Shows the whole chosen record next to the table"));
        detailsButton.setSelected(settings.details());
        detailsButton.setOnAction(_ -> arrange());
        List.of(backButton, findButton, groupButton, detailsButton).forEach(button -> {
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
        columnCount.setMinWidth(USE_PREF_SIZE);
        columnCount.setTooltip(new Tooltip("The table and its export have only these columns. The whole record is in Details,\n"
            + "and the filter, the search and JSONPath also find what is in the others."));
        final var bar = new HBox(10, backButton, trail, facts, Nodes.space(), rowCount, columnCount, emptyColumns, exportBar, findButton, groupButton,
            detailsButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("trail");
        groupButton.textProperty().bind(bar.widthProperty().map(width -> width.doubleValue() < MIN_BAR_WIDTH ? "Group" : "Group columns"));
        return bar;
    }

    private void createTrail() {
        trail.getChildren().clear();
        if (shown.found() != null) {
            addTrailLink("", Place.of(model), false);
            addTrailLink("JSONPath", shown, true);
        } else if (shown.shape() != null) {
            shown.shape().trail().forEach(shape -> addTrailLink(shape.name(), Place.of(shape), shape == shown.shape()));
            trail.getChildren().add(Nodes.label("in all the records", "hint", "small"));
        } else {
            shown.location().trail().forEach(place ->
                addTrailLink(place.getParent() == null ? "" : place.label(), Place.at(place), place == shown.location()));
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
        final var filtered = filter;
        final var orders = table.getSortOrder().stream().filter(DataColumn.class::isInstance).map(DataColumn.class::cast).map(DataColumn::order).toList();
        filling = Background.compute(large, () -> JsonOrder.sort(filtered.filterRows(searched.filterRows(all)), orders), found -> {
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
        }, failure -> {
            rows.clear();
            showFailure(failure);
        });
    }

    private Node createPlaceholder() {
        if (shown.found() != null && records.rows().isEmpty()) {
            return new Label("The expression finds nothing in this response.");
        }
        if (filter.isActive()) {
            final var clear = new Hyperlink("Clear the filter");
            clear.setOnAction(_ -> filterBar.clear());
            return createPlaceholder(search.isActive() ? "No row matches both the search and the filter." : "No row matches the filter.", clear);
        }
        if (!search.isActive() || search.count() == 0) {
            return new Label(search.isActive() ? "No match" : "Nothing to show");
        }
        final var all = new Hyperlink("Search in the whole response");
        all.setOnAction(_ -> go(Place.of(model)));
        return createPlaceholder("No match here, but there are matches in other parts.", all);
    }

    private static Node createPlaceholder(String text, Hyperlink link) {
        final var box = new VBox(6, new Label(text), link);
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
     * Leaves out what is around the table when there is no room for it. The user can still ask for the details.
     */
    void fit(double width) {
        final var small = width < MIN_WIDTH_WITH_PARTS;
        // Without a width, it is not in the window yet
        if (width <= 0 || small == narrow) {
            return;
        }
        narrow = small;
        if (narrow) {
            detailsWaiting = detailsButton.isSelected();
            detailsButton.setSelected(false);
        } else if (detailsWaiting) {
            detailsButton.setSelected(true);
        }
        arrange();
    }

    /**
     * Puts next to the table only what is useful for what is shown.
     */
    private void arrange() {
        final var hasOutline = settings.outline() && !model.children().isEmpty() && !narrow;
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
        if (!arrangedNarrow) {
            keepPositions();
        }
        arrangedNarrow = narrow;
        split.getItems().setAll(panes);
        SplitPane.setResizableWithParent(outline, false);
        if (hasOutline) {
            split.setDividerPosition(0, outlinePosition);
        }
        if (hasDetails) {
            split.setDividerPosition(hasOutline ? 1 : 0, detailsPosition);
        }
    }

    private void keepPositions() {
        final var positions = split.getDividerPositions();
        if (split.getItems().contains(outline)) {
            outlinePosition = positions[0];
        }
        if (split.getItems().contains(details)) {
            detailsPosition = positions[positions.length - 1];
        }
    }

    private void createColumns() {
        table.getSortOrder().clear();
        table.getColumns().clear();
        Nodes.show(emptyColumns, false);
        final var all = records.columns();
        Nodes.show(columnCount, !shown.isRecord() && all.size() > MAX_COLUMNS);
        if (shown.isRecord()) {
            return;
        }
        columnCount.setText("first " + MAX_COLUMNS + " of " + all.size() + " columns");
        final var columns = all.stream().limit(MAX_COLUMNS).toList();
        final var created = new ArrayList<TableColumn<JsonLocation, ?>>(List.of(createPlaceColumn()));
        columns.forEach(column -> created.add(createColumn(column, "", Function.identity())));
        table.getColumns().setAll(created);
        if (records.mixed()) {
            table.getColumns().add(createValueColumn(JsonRecords.VALUE_COLUMN, JsonRecords.VALUE_COLUMN,
                row -> row.getNode().isObject() ? null : row));
        }
        final var hidden = columns.stream().filter(JsonColumn::empty).count();
        emptyColumns.setText("Show " + hidden + (hidden == 1 ? " empty column" : " empty columns"));
        Nodes.show(emptyColumns, hidden > 0 && settings.hideEmptyColumns());
        updateHeaders(table.getColumns());
    }

    /**
     * The index in the list, or the whole path when the rows come from many lists.
     */
    private TableColumn<JsonLocation, JsonLocation> createPlaceColumn() {
        final var many = shown.location() == null;
        final var column = new DataColumn(many ? "Path" : "#", "", row -> IntNode.valueOf(row.getIndex()));
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(_ -> new PlaceCell(many));
        // Only one list has an index for each of its rows
        column.setSortable(!many);
        final var longest = many ? records.rows().stream().limit(WIDTH_SAMPLE).mapToInt(row -> PlaceCell.describe(row).length()).max().orElse(0) : 0;
        column.setPrefWidth(many ? Math.clamp(longest * 7.8 + 22, 100, 320) : 50);
        return column;
    }

    /**
     * @param around the path of the group which the column is in, with a dot at its end, or an empty text
     */
    private TableColumn<JsonLocation, JsonLocation> createColumn(JsonColumn column, String around, Function<JsonLocation, JsonLocation> owner) {
        final Function<JsonLocation, JsonLocation> value = owner.andThen(place -> place == null ? null : place.child(column.name()));
        final TableColumn<JsonLocation, JsonLocation> created;
        if (column.children().isEmpty()) {
            created = createValueColumn(column.name(), around + column.name(), value);
        } else {
            created = new TableColumn<>(column.name());
            column.children().forEach(child -> created.getColumns().add(createColumn(child, around + column.name() + ".", value)));
        }
        created.setVisible(!column.empty() || !settings.hideEmptyColumns());
        return created;
    }

    private TableColumn<JsonLocation, JsonLocation> createValueColumn(String title, String path, Function<JsonLocation, JsonLocation> value) {
        final var column = new DataColumn(title, path, row -> {
            final var found = value.apply(row);
            return found == null ? null : found.getNode();
        });
        column.setContextMenu(new ContextMenu(createItem("Filter by " + path + "…", () -> filterBar.start(JsonFilter.writeStart(path) + "= ")),
            createItem("Summary of " + path, () -> showSummary(column))));
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
        column.setCellFactory(_ -> new ValueCell());
        final var longest = records.rows().stream().limit(WIDTH_SAMPLE).map(value).mapToInt(location ->
            location == null ? 0 : Json.preview(location.getNode()).length() + (location.getNode().isContainer() ? 5 : 0)).max().orElse(0);
        // A little more than the title, for the arrow of the sort
        column.setPrefWidth(Math.clamp(Math.max(title.length() + 2, longest) * 7.8 + 22, 56, 320));
        return column;
    }

    /**
     * What the menu of a value has for its column.
     */
    private List<MenuItem> createColumnItems(DataColumn column, JsonLocation location) {
        if (column.path.isEmpty()) {
            return List.of();
        }
        final var value = Json.preview(location.getNode());
        final var items = new ArrayList<MenuItem>(List.of(new SeparatorMenuItem()));
        if (!location.getNode().isContainer() && FilterBar.canWrite(value)) {
            final var same = JsonFilter.write(column.path, true, value);
            final var other = JsonFilter.write(column.path, false, value);
            items.add(createItem("Keep only " + same, () -> filterBar.add(same)));
            items.add(createItem("Leave out " + same, () -> filterBar.add(other)));
        }
        items.add(createItem("Summary of " + column.path, () -> showSummary(column)));
        return items;
    }

    /**
     * Sums up a column for the rows which are shown now.
     */
    private void showSummary(DataColumn column) {
        final var summed = List.copyOf(rows);
        final var title = column.getStyleableNode();
        new SummaryPopup(column.path, rowCount.getText(), filterBar::add)
            .open(title == null ? table : title, large, () -> JsonSummary.of(summed, column.value));
    }

    private static MenuItem createItem(String text, Runnable action) {
        final var item = new MenuItem(text);
        // The name of a column may have an underscore
        item.setMnemonicParsing(false);
        item.setOnAction(_ -> action.run());
        return item;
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
     * What is shown: a place of the answer, a part of the model which is in many places, or what an expression has found. Only
     * one of them is not null.
     */
    private record Place(JsonLocation location, JsonShape shape, Found found) {

        private static Place at(JsonLocation location) {
            return new Place(location, null, null);
        }

        private static Place of(JsonShape shape) {
            return shape.single().map(Place::at).orElseGet(() -> new Place(null, shape, null));
        }

        /** Whether it is a single object, which is shown as a tree and not as a table. */
        private boolean isRecord() {
            return location != null && location.getNode().isObject();
        }

        private List<JsonLocation> rows() {
            if (location == null) {
                return found == null ? shape.records() : found.rows;
            }
            return location.getNode().isArray() ? location.children() : List.of(location);
        }

        private boolean isSameAs(Place other) {
            if (found != null || other.found != null) {
                return found != null && other.found != null && found.expression.equals(other.found.expression);
            }
            return shape == other.shape && (location == null || other.location != null && location.path().equals(other.location.path()));
        }

    }

    private record Found(String expression, List<JsonLocation> rows) {
    }

    /**
     * A column which knows how to sort the rows by itself.
     */
    private static final class DataColumn extends TableColumn<JsonLocation, JsonLocation> {

        /** The name of the column in the filter. */
        private final String path;
        private final Function<JsonLocation, JsonNode> value;

        private DataColumn(String title, String path, Function<JsonLocation, JsonNode> value) {
            super(title);
            this.path = path;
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
                JsonCells.showName(this, whole ? describe(location) : String.valueOf(location.getIndex()), JsonSearch.NONE);
            }
        }

        /** The whole path, without the sign of the answer itself. */
        private static String describe(JsonLocation location) {
            return location.path().substring(1);
        }

    }

    private final class ValueCell extends TableCell<JsonLocation, JsonLocation> {

        private ValueCell() {
            getStyleClass().add("value-cell");
            JsonCells.addMenu(this, this::getItem, JsonExplorer.this::show,
                location -> getTableColumn() instanceof DataColumn column ? createColumnItems(column, location) : List.of());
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
