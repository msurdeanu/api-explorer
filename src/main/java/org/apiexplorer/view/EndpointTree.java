package org.apiexplorer.view;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.HBox;
import lombok.Setter;
import org.apiexplorer.openapi.Operation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The endpoints of the document, grouped by their tags.
 */
public class EndpointTree extends TreeView<EndpointTree.Entry> {

    private List<Operation> operations = List.of();
    private Operation selected;
    /** Set while the tree is filled, when a selection is not a click of the user. */
    private boolean filling;

    /** Called when the user chooses an endpoint. */
    @Setter
    private Consumer<Operation> onSelected = _ -> { };

    public EndpointTree() {
        setShowRoot(false);
        setRoot(new TreeItem<>());
        setCellFactory(_ -> new EntryCell());
        getSelectionModel().selectedItemProperty().addListener((_, _, item) -> {
            if (!filling && item != null && item.getValue().operation() != null) {
                selected = item.getValue().operation();
                onSelected.accept(selected);
            }
        });
    }

    /**
     * Shows other endpoints.
     *
     * @param current the one which is already open, or null
     */
    void setOperations(List<Operation> operations, Operation current) {
        this.operations = operations;
        selected = current;
        filter("");
    }

    /**
     * Shows only the endpoints which have all the words of the search.
     */
    void filter(String search) {
        filling = true;
        final var groups = new LinkedHashMap<String, TreeItem<Entry>>();
        TreeItem<Entry> current = null;
        for (final var operation : operations) {
            if (search.isBlank() || operation.matches(search)) {
                final var item = new TreeItem<>(new Entry(operation.tag(), operation));
                groups.computeIfAbsent(operation.tag(), tag -> new TreeItem<>(new Entry(tag, null))).getChildren().add(item);
                current = operation == selected ? item : current;
            }
        }
        groups.values().forEach(group -> group.setExpanded(true));
        getRoot().getChildren().setAll(groups.values());
        getSelectionModel().clearSelection();
        if (current != null) {
            getSelectionModel().select(current);
        }
        filling = false;
    }

    /**
     * Opens the first endpoint found.
     */
    void selectFirst() {
        getRoot().getChildren().stream().findFirst().map(group -> group.getChildren().getFirst()).ifPresent(item -> {
            getSelectionModel().select(item);
            requestFocus();
        });
    }

    /**
     * A row of the tree.
     *
     * @param operation the endpoint, or null for the row of a tag
     */
    public record Entry(String tag, Operation operation) {
    }

    private static final class EntryCell extends TreeCell<Entry> {

        private static final Map<String, String> SHORT_METHODS = Map.of("DELETE", "DEL", "OPTIONS", "OPT");

        @Override
        protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            setText(null);
            setGraphic(null);
            setTooltip(null);
            if (empty || entry == null) {
                return;
            }
            final var operation = entry.operation();
            if (operation == null) {
                setText(entry.tag());
                return;
            }
            final var badge = Nodes.methodBadge(operation.method());
            badge.setText(SHORT_METHODS.getOrDefault(operation.method(), operation.method()));
            badge.getStyleClass().add("method-small");
            final var path = new Label(operation.path());
            if (operation.deprecated()) {
                path.getStyleClass().add("hint");
            }
            final var row = new HBox(8, badge, path);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
            setTooltip(new Tooltip(operation.method() + " " + operation.path() + (operation.summary().isBlank() ? "" : "\n" + operation.summary())));
        }

    }

}
