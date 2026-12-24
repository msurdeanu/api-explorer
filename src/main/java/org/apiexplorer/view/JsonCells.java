package org.apiexplorer.view;

import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonLocation;
import org.apiexplorer.json.JsonSearch;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * How a value of an answer looks, in the table and in the tree.
 */
final class JsonCells {

    private static final List<String> STYLES = List.of("json-string", "json-integer", "json-number", "json-boolean", "json-null",
        "json-object", "json-array", "match");
    private static final int MAX_CELL_TEXT = 500;
    private static final int LONG_TEXT = 45;
    private static final int MAX_TOOLTIP = 2000;

    private JsonCells() {
    }

    /**
     * Shows a value, or nothing for null.
     */
    static void showValue(Labeled cell, JsonLocation location, JsonSearch search) {
        clear(cell);
        if (location == null) {
            return;
        }
        final var node = location.getNode();
        final var text = Json.preview(node);
        cell.setText(oneLine(text));
        cell.getStyleClass().add("json-" + Json.typeName(node));
        // What only contains a match is marked by the inner model, so that the match itself stands out
        if (!node.isContainer() && search.matchesIn(location)) {
            cell.getStyleClass().add("match");
        }
        if (text.length() > LONG_TEXT && !node.isContainer()) {
            cell.setTooltip(createTooltip(text));
        }
    }

    /**
     * The beginning of a text, for a place with a single line.
     */
    static String oneLine(String text) {
        return cut(text, MAX_CELL_TEXT).replace("\r", "").replace("\n", " ⏎ ");
    }

    static Tooltip createTooltip(String text) {
        final var tooltip = new Tooltip(cut(text, MAX_TOOLTIP));
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(600);
        return tooltip;
    }

    private static String cut(String text, int length) {
        return text.length() > length ? text.substring(0, length) + "…" : text;
    }

    static void showName(Labeled cell, String name, JsonSearch search) {
        clear(cell);
        cell.setText(name);
        if (search.matchesName(name)) {
            cell.getStyleClass().add("match");
        }
    }

    static void clear(Labeled cell) {
        cell.setText(null);
        cell.setGraphic(null);
        cell.setTooltip(null);
        cell.getStyleClass().removeAll(STYLES);
    }

    /**
     * Gives a cell the menu of its value. The menu is made only when it is asked for, because the cells change all the time
     * while the user scrolls.
     */
    static void addMenu(Control cell, Supplier<JsonLocation> value, Consumer<JsonLocation> onOpen) {
        addMenu(cell, value, onOpen, _ -> List.of());
    }

    /**
     * @param more what else the menu has for a value
     */
    static void addMenu(Control cell, Supplier<JsonLocation> value, Consumer<JsonLocation> onOpen, Function<JsonLocation, List<MenuItem>> more) {
        cell.setOnContextMenuRequested(event -> {
            final var location = value.get();
            if (location != null) {
                final var menu = createMenu(location, onOpen);
                menu.getItems().addAll(more.apply(location));
                menu.show(cell, event.getScreenX(), event.getScreenY());
                event.consume();
            }
        });
    }

    /**
     * The menu of a value.
     *
     * @param onOpen what opens an object or a list as a table of its own, or null when nothing does
     */
    private static ContextMenu createMenu(JsonLocation location, Consumer<JsonLocation> onOpen) {
        final var node = location.getNode();
        final var copyValue = new MenuItem(node.isContainer() ? "Copy as JSON" : "Copy value");
        copyValue.setOnAction(_ -> Nodes.copy(node.isContainer() ? Json.pretty(node) : Json.preview(node)));
        final var copyPath = new MenuItem("Copy path");
        copyPath.setOnAction(_ -> Nodes.copy(location.path()));
        final var menu = new ContextMenu(copyValue, copyPath);
        if (node.isContainer() && onOpen != null) {
            final var open = new MenuItem("Open as table");
            open.setOnAction(_ -> onOpen.accept(location));
            menu.getItems().addFirst(open);
        } else if (!node.isContainer() && location.getParent() != null) {
            final var copyParent = new MenuItem("Copy the object around it as JSON");
            copyParent.setOnAction(_ -> Nodes.copy(Json.pretty(location.getParent().getNode())));
            menu.getItems().add(copyParent);
        }
        return menu;
    }

}
