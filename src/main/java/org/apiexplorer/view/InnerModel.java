package org.apiexplorer.view;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonColumns;
import org.apiexplorer.json.JsonLocation;
import org.apiexplorer.json.JsonSearch;

import java.util.List;

/**
 * An object or a list inside a cell. Closed, it is a single line; open, it is a small table, whose cells may contain other
 * models in the same way.
 */
final class InnerModel extends VBox {

    private static final int MAX_ROWS = 25;
    private static final int MAX_COLUMNS = 25;
    private static final int MAX_CELL_WIDTH = 420;

    private final Owner owner;

    InnerModel(JsonLocation location, Owner owner) {
        this.owner = owner;
        getStyleClass().add("inner-model");
        setFillWidth(false);
        final var open = owner.isOpen(location);
        getChildren().add(createHeader(location, open));
        if (open) {
            getChildren().add(createGrid(location));
            if (location.getNode().size() > MAX_ROWS) {
                final var all = new Hyperlink("Show all " + location.getNode().size());
                all.setOnAction(_ -> owner.show(location));
                getChildren().add(all);
            }
        }
    }

    private HBox createHeader(JsonLocation location, boolean open) {
        final var toggle = new Label();
        JsonCells.showValue(toggle, location, owner.search());
        toggle.setText((open ? "▾ " : "▸ ") + toggle.getText());
        toggle.getStyleClass().add("inner-toggle");
        if (owner.search().matchesIn(location)) {
            toggle.getStyleClass().add("match-inside");
        }
        toggle.setMinWidth(USE_PREF_SIZE);
        toggle.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                owner.toggle(location);
                event.consume();
            }
        });
        final var full = Nodes.label("⤢", "inner-open");
        full.setTooltip(new Tooltip("Open as table"));
        full.setMinWidth(USE_PREF_SIZE);
        full.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                owner.show(location);
                event.consume();
            }
        });
        final var header = new HBox(6, toggle, full);
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private GridPane createGrid(JsonLocation location) {
        final var grid = new GridPane();
        grid.getStyleClass().add("inner-grid");
        final var children = location.children();
        final var rows = children.subList(0, Math.min(MAX_ROWS, children.size()));
        final var columns = location.getNode().isArray() ? JsonColumns.of(rows.stream().map(JsonLocation::getNode).toList()) : List.<String>of();
        if (columns.isEmpty()) {
            for (int i = 0; i < rows.size(); i++) {
                grid.add(createName(rows.get(i).label()), 0, i);
                grid.add(createValue(rows.get(i)), 1, i);
            }
        } else {
            fillTable(grid, columns.subList(0, Math.min(MAX_COLUMNS, columns.size())), rows);
        }
        return grid;
    }

    private void fillTable(GridPane grid, List<String> columns, List<JsonLocation> rows) {
        for (int i = 0; i < columns.size(); i++) {
            grid.add(createName(columns.get(i)), i, 0);
        }
        for (int i = 0; i < rows.size(); i++) {
            final var row = rows.get(i);
            if (!row.getNode().isObject()) {
                // An item which is not an object, among others which are
                grid.add(createValue(row), 0, i + 1, columns.size(), 1);
                continue;
            }
            for (int j = 0; j < columns.size(); j++) {
                grid.add(createValue(row.child(columns.get(j))), j, i + 1);
            }
        }
    }

    private Label createName(String name) {
        final var label = new Label();
        JsonCells.showName(label, name, owner.search());
        label.getStyleClass().addAll("inner-cell", "inner-name");
        label.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        label.setMinWidth(USE_PREF_SIZE);
        return label;
    }

    private Node createValue(JsonLocation location) {
        if (location != null && location.getNode().isContainer() && !location.getNode().isEmpty()) {
            final var box = new HBox(new InnerModel(location, owner));
            box.getStyleClass().add("inner-cell");
            return box;
        }
        final var label = new Label();
        JsonCells.showValue(label, location, owner.search());
        label.getStyleClass().add("inner-cell");
        label.setMinWidth(location == null ? 0 : Math.min(MAX_CELL_WIDTH, 24 + 6.0 * Json.preview(location.getNode()).length()));
        label.setPrefHeight(USE_COMPUTED_SIZE);
        label.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        if (location != null) {
            JsonCells.addMenu(label, () -> location, owner::show);
        }
        return label;
    }

    /**
     * The table which contains the models, and which remembers the open ones.
     */
    interface Owner {

        boolean isOpen(JsonLocation location);

        void toggle(JsonLocation location);

        /** Fills the whole table with the location. */
        void show(JsonLocation location);

        JsonSearch search();

    }

}
