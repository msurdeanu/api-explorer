package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.ObservableList;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonLocation;
import org.apiexplorer.json.JsonSearch;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * An answer as a tree. A search leaves only the branches with a match in them, open.
 */
final class JsonTree extends TreeTableView<JsonLocation> {

    /** With more matches than this, the branches stay closed. */
    private static final int MAX_OPEN_MATCHES = 500;
    private static final int MAX_EXPANDED = 5000;
    private static final int MAX_GROUP = 1000;

    /** In a record, an object or a list up to this size is open from the beginning. */
    private static final int MAX_OPEN_SIZE = 12;

    private final JsonLocation root;
    private final boolean whole;
    private final boolean filtering;
    private final Consumer<JsonLocation> onOpen;
    private JsonSearch search = JsonSearch.NONE;

    private JsonTree(JsonLocation root, boolean whole, boolean filtering, Consumer<JsonLocation> onOpen) {
        this.root = root;
        this.whole = whole;
        this.filtering = filtering;
        this.onOpen = onOpen;

        final var names = new TreeTableColumn<JsonLocation, Item>("Name");
        names.setPrefWidth(340);
        names.setCellFactory(_ -> new Cell(true));
        names.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>((Item) cell.getValue()));
        final var values = new TreeTableColumn<JsonLocation, Item>("Value");
        values.setPrefWidth(560);
        values.setCellFactory(_ -> new Cell(false));
        values.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>((Item) cell.getValue()));
        final var types = new TreeTableColumn<JsonLocation, String>("Type");
        types.setPrefWidth(100);
        types.setCellValueFactory(cell -> new ReadOnlyStringWrapper(((Item) cell.getValue()).typeName()));
        getColumns().add(names);
        getColumns().add(values);
        if (whole) {
            getColumns().add(types);
        } else {
            names.setPrefWidth(170);
            names.setMinWidth(100);
            setColumnResizePolicy(CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            getStyleClass().add(Styles.DENSE);
            setShowRoot(!root.getNode().isContainer());
        }
        // The order of the answer is part of what is tested
        getColumns().forEach(column -> column.setSortable(false));
    }

    /**
     * A whole answer. It is empty until its first {@link #setSearch}, which is made when the tree is shown.
     *
     * @param onOpen what opens an object or a list as a table, or null when there is no table
     */
    static JsonTree ofAnswer(JsonNode json, Consumer<JsonLocation> onOpen) {
        return new JsonTree(JsonLocation.root(json), true, true, onOpen);
    }

    /**
     * A single record, with its small parts open.
     *
     * @param filtering whether a search hides what does not match, or only marks what matches
     */
    static JsonTree ofRecord(JsonLocation record, boolean filtering, Consumer<JsonLocation> onOpen) {
        final var tree = new JsonTree(record, false, filtering, onOpen);
        tree.fill();
        return tree;
    }

    void setSearch(JsonSearch search) {
        if (this.search == search && getRoot() != null) {
            return;
        }
        this.search = search;
        fill();
    }

    /**
     * Opens all the branches, up to a number of rows which can still be drawn quickly.
     */
    void expandAll() {
        expand(getRoot(), MAX_EXPANDED);
    }

    void collapseAll() {
        fill();
        getRoot().getChildren().forEach(item -> item.setExpanded(false));
    }

    private void fill() {
        final var item = new Item(root, null, filtering ? search : JsonSearch.NONE);
        item.setExpanded(true);
        if (!whole) {
            item.getChildren().stream().filter(child -> child.getValue().getNode().size() <= MAX_OPEN_SIZE).forEach(child -> child.setExpanded(true));
        }
        setRoot(item);
    }

    private static int expand(TreeItem<JsonLocation> item, int limit) {
        if (limit <= 0 || item.isLeaf()) {
            return limit;
        }
        var left = limit - item.getChildren().size();
        for (final var child : item.getChildren()) {
            left = expand(child, left);
        }
        item.setExpanded(true);
        return left;
    }

    /**
     * Its children are made when it is opened. Those of a very long list are put in groups, because the tree is slow with
     * many rows next to each other.
     */
    private static final class Item extends TreeItem<JsonLocation> {

        private final JsonSearch search;
        /** What is in a group of a long list, or null for a value of the answer. */
        private final List<JsonLocation> group;
        private boolean filled;

        private Item(JsonLocation location, List<JsonLocation> group, JsonSearch search) {
            super(location);
            this.group = group;
            this.search = search;
            if (search.isActive() && search.count() <= MAX_OPEN_MATCHES && location.getNode().isContainer()) {
                setExpanded(true);
            }
        }

        @Override
        public boolean isLeaf() {
            return getValue().getNode().isEmpty();
        }

        @Override
        public ObservableList<TreeItem<JsonLocation>> getChildren() {
            if (!filled) {
                filled = true;
                super.getChildren().setAll(createChildren());
            }
            return super.getChildren();
        }

        private List<Item> createChildren() {
            if (group != null) {
                return group.stream().map(this::createItem).toList();
            }
            final var children = getValue().children().stream()
                .filter(child -> !search.isActive() || search.matchesName(child.getName()) || search.matchesIn(child)).toList();
            if (children.size() <= MAX_GROUP) {
                return children.stream().map(this::createItem).toList();
            }
            final var groups = new ArrayList<Item>();
            for (int start = 0; start < children.size(); start += MAX_GROUP) {
                groups.add(new Item(getValue(), children.subList(start, Math.min(children.size(), start + MAX_GROUP)), search));
            }
            return groups;
        }

        private Item createItem(JsonLocation child) {
            // What is inside a branch found by its name is shown whole
            return new Item(child, null, search.matchesIn(child) ? search : JsonSearch.NONE);
        }

        private String label() {
            return group == null ? getValue().label() : group.getFirst().label() + " … " + group.getLast().label();
        }

        private String typeName() {
            return group == null ? Json.typeName(getValue().getNode()) : "";
        }

    }

    private final class Cell extends TreeTableCell<JsonLocation, Item> {

        private final boolean forName;

        private Cell(boolean forName) {
            this.forName = forName;
            JsonCells.addMenu(this, () -> getItem() == null || getItem().group != null ? null : getItem().getValue(), onOpen);
            if (forName) {
                getStyleClass().add("name-cell");
            } else {
                setContentDisplay(ContentDisplay.RIGHT);
            }
        }

        @Override
        protected void updateItem(Item item, boolean empty) {
            super.updateItem(item, empty);
            JsonCells.clear(this);
            if (empty || item == null) {
                return;
            }
            final var location = item.getValue();
            if (forName) {
                JsonCells.showName(this, item.label(), search);
            } else if (item.group != null) {
                setText(item.group.size() + (search.isActive() ? " items found" : " items"));
            } else {
                JsonCells.showValue(this, location, search);
                if (onOpen != null && location != root && location.getNode().isContainer() && !location.getNode().isEmpty()) {
                    setGraphic(createOpenLink(location));
                }
            }
        }

        private Label createOpenLink(JsonLocation location) {
            final var link = Nodes.label("⤢", "inner-open");
            link.setTooltip(new Tooltip("Open"));
            link.setOnMouseClicked(event -> {
                onOpen.accept(location);
                event.consume();
            });
            return link;
        }

    }

}
