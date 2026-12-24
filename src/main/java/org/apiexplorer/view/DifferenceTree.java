package org.apiexplorer.view;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.ObservableList;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import org.apiexplorer.json.Difference;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonLocation;
import org.apiexplorer.json.JsonSearch;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Two answers side by side, as a tree whose rows are coloured by what is different.
 */
final class DifferenceTree extends TreeTableView<Difference> {

    private static final List<String> ROW_STYLES = List.of("diff-changed", "diff-first", "diff-second");
    /** With more differences than this, the branches stay closed. */
    private static final int MAX_OPEN = 500;
    /** The tree is slow with many rows next to each other, so those of a longer list are put in groups. */
    private static final int MAX_GROUP = 1000;

    private final String firstName;
    private final String secondName;
    private final Consumer<String> onIgnore;

    /**
     * Creates the tree.
     *
     * @param onIgnore what leaves a property out of the comparison
     */
    DifferenceTree(String firstName, String secondName, Consumer<String> onIgnore) {
        this.firstName = firstName;
        this.secondName = secondName;
        this.onIgnore = onIgnore;

        final var names = new TreeTableColumn<Difference, String>("Name");
        names.setPrefWidth(280);
        names.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getValue().name()));
        final var kinds = new TreeTableColumn<Difference, String>("Difference");
        kinds.setPrefWidth(170);
        kinds.setCellValueFactory(cell -> new ReadOnlyStringWrapper(describe(cell.getValue().getValue())));
        getColumns().add(names);
        getColumns().add(createValueColumn(firstName, Difference::first));
        getColumns().add(createValueColumn(secondName, Difference::second));
        getColumns().add(kinds);
        // The order of the answer is part of what is compared
        getColumns().forEach(column -> column.setSortable(false));
        setRowFactory(_ -> new Row());
    }

    /**
     * Shows a comparison, already without the rows which are not wanted.
     */
    void show(Difference difference) {
        final var differences = difference.count(Difference.Kind.CHANGED) + difference.count(Difference.Kind.ONLY_FIRST)
            + difference.count(Difference.Kind.ONLY_SECOND);
        final var root = new Item(difference, differences <= MAX_OPEN);
        root.setExpanded(true);
        setRoot(root);
    }

    private String describe(Difference difference) {
        return switch (difference.kind()) {
            case CHANGED -> "changed";
            case ONLY_FIRST -> "only in " + firstName;
            case ONLY_SECOND -> "only in " + secondName;
            default -> difference.reordered() ? "another order" : "";
        };
    }

    private TreeTableColumn<Difference, JsonNode> createValueColumn(String title, Function<Difference, JsonNode> value) {
        final var column = new TreeTableColumn<Difference, JsonNode>(title);
        column.setPrefWidth(330);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue().getValue())));
        column.setCellFactory(_ -> new ValueCell());
        return column;
    }

    /**
     * Its children are made when it is opened.
     */
    private static final class Item extends TreeItem<Difference> {

        private final boolean open;
        private boolean filled;

        private Item(Difference difference, boolean open) {
            super(difference);
            this.open = open;
            // What only one answer has is seen in its row, so it stays closed
            setExpanded(open && difference.kind() == Difference.Kind.INSIDE);
        }

        @Override
        public boolean isLeaf() {
            return getValue().children().isEmpty();
        }

        @Override
        public ObservableList<TreeItem<Difference>> getChildren() {
            if (!filled) {
                filled = true;
                super.getChildren().setAll(group(getValue().children()).stream().map(child -> new Item(child, open)).toList());
            }
            return super.getChildren();
        }

        private static List<Difference> group(List<Difference> children) {
            if (children.size() <= MAX_GROUP) {
                return children;
            }
            final var groups = new ArrayList<Difference>();
            for (int start = 0; start < children.size(); start += MAX_GROUP) {
                final var group = children.subList(start, Math.min(children.size(), start + MAX_GROUP));
                final var same = group.stream().allMatch(child -> child.kind() == Difference.Kind.SAME);
                groups.add(new Difference(group.getFirst().name() + " … " + group.getLast().name(), same ? Difference.Kind.SAME : Difference.Kind.INSIDE,
                    null, null, group, false));
            }
            return groups;
        }

    }

    private final class Row extends TreeTableRow<Difference> {

        @Override
        protected void updateItem(Difference difference, boolean empty) {
            super.updateItem(difference, empty);
            getStyleClass().removeAll(ROW_STYLES);
            setContextMenu(null);
            if (empty || difference == null) {
                return;
            }
            switch (difference.kind()) {
                case CHANGED -> getStyleClass().add("diff-changed");
                case ONLY_FIRST -> getStyleClass().add("diff-first");
                case ONLY_SECOND -> getStyleClass().add("diff-second");
                default -> {
                    // Nothing different in the row itself
                }
            }
            // A group has no value of its own
            if (difference.first() != null || difference.second() != null) {
                setContextMenu(createMenu(difference));
            }
        }

        private ContextMenu createMenu(Difference difference) {
            final var menu = new ContextMenu();
            if (!difference.name().startsWith("[") && getTreeItem() != null && getTreeItem().getParent() != null) {
                final var ignore = new MenuItem("Ignore the field “" + difference.name() + "”");
                ignore.setOnAction(_ -> onIgnore.accept(difference.name()));
                menu.getItems().add(ignore);
            }
            addCopy(menu, firstName, difference.first());
            addCopy(menu, secondName, difference.second());
            return menu;
        }

        private static void addCopy(ContextMenu menu, String name, JsonNode node) {
            if (node != null) {
                final var copy = new MenuItem("Copy from " + name);
                copy.setOnAction(_ -> Nodes.copy(node.isContainer() ? Json.pretty(node) : Json.preview(node)));
                menu.getItems().add(copy);
            }
        }

    }

    private static final class ValueCell extends TreeTableCell<Difference, JsonNode> {

        @Override
        protected void updateItem(JsonNode node, boolean empty) {
            super.updateItem(node, empty);
            JsonCells.showValue(this, empty || node == null ? null : JsonLocation.root(node), JsonSearch.NONE);
        }

    }

}
