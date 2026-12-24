package org.apiexplorer.view;

import javafx.geometry.Pos;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import lombok.Setter;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.openapi.Operation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The endpoints of the document, grouped by their tags. The favorite and the recent ones are also at the top, while there is
 * no search.
 */
public class EndpointTree extends TreeView<EndpointTree.Entry> {

    private final TreeItem<Entry> favorites = createGroup("Favorites");
    private final TreeItem<Entry> recent = createGroup("Recent");

    private List<Operation> operations = List.of();
    private Map<String, Operation> operationsByKey = Map.of();
    private HandyEndpoints endpoints = HandyEndpoints.NONE;
    private Operation selected;
    private boolean searching;
    /** Set while the tree is filled, when a selection is not a click of the user. */
    private boolean filling;

    /** Called when the user chooses an endpoint. */
    @Setter
    private Consumer<Operation> onSelected = _ -> { };
    /** Called to open an endpoint in one more tab. */
    @Setter
    private Consumer<Operation> onOpenedInTab = _ -> { };
    /** Called to open an endpoint next to the one in use. */
    @Setter
    private Consumer<Operation> onOpenedBeside = _ -> { };
    /** Called to make an endpoint a favorite, or an ordinary one again. */
    @Setter
    private Consumer<Operation> onFavoriteToggled = _ -> { };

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
    void setOperations(List<Operation> operations, Operation current, HandyEndpoints endpoints) {
        this.operations = operations;
        operationsByKey = operations.stream().collect(Collectors.toMap(Operation::key, operation -> operation, (first, _) -> first));
        this.endpoints = endpoints;
        selected = current;
        filter("");
    }

    /**
     * Selects the endpoint which is in use now, or none for null.
     */
    void select(Operation current) {
        if (current == selected) {
            return;
        }
        selected = current;
        filling = true;
        getSelectionModel().clearSelection();
        selectCurrent(null);
        filling = false;
    }

    /**
     * Shows other favorite and recent endpoints. The rest of the tree stays as the user has left it.
     */
    void setEndpoints(HandyEndpoints endpoints) {
        this.endpoints = endpoints;
        final var chosen = getSelectionModel().getSelectedItem();
        final var group = chosen == null ? null : chosen.getParent();
        filling = true;
        showGroups(getRoot().getChildren().stream().filter(other -> other != favorites && other != recent).toList());
        getSelectionModel().clearSelection();
        if (chosen != null && chosen.getParent() != null) {
            // It may be on another row now
            getSelectionModel().select(chosen);
        } else if (chosen != null) {
            selectCurrent(group);
        }
        filling = false;
    }

    /**
     * Shows only the endpoints which have all the words of the search.
     */
    void filter(String search) {
        filling = true;
        searching = !search.isBlank();
        final var groups = new LinkedHashMap<String, TreeItem<Entry>>();
        for (final var operation : operations) {
            if (!searching || operation.matches(search)) {
                groups.computeIfAbsent(operation.tag(), EndpointTree::createGroup).getChildren().add(createItem(operation));
            }
        }
        showGroups(List.copyOf(groups.values()));
        getSelectionModel().clearSelection();
        selectCurrent(null);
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

    private void showGroups(List<TreeItem<Entry>> tags) {
        fill(favorites, endpoints.favorites());
        fill(recent, endpoints.recent());
        final var groups = new ArrayList<TreeItem<Entry>>();
        // A search would find them twice
        Stream.of(favorites, recent).filter(group -> !searching && !group.getChildren().isEmpty()).forEach(groups::add);
        groups.addAll(tags);
        getRoot().getChildren().setAll(groups);
    }

    /**
     * Leaves out the endpoints which the document does not have now.
     */
    private void fill(TreeItem<Entry> group, List<String> keys) {
        group.getChildren().setAll(keys.stream().map(operationsByKey::get).filter(Objects::nonNull).map(EndpointTree::createItem).toList());
    }

    /**
     * Selects the endpoint which is open, without opening a group closed by the user.
     *
     * @param preferred the group to look in before the others, or null
     */
    private void selectCurrent(TreeItem<Entry> preferred) {
        Stream.concat(Stream.ofNullable(preferred), getRoot().getChildren().stream()).filter(TreeItem::isExpanded)
            .flatMap(group -> group.getChildren().stream()).filter(item -> item.getValue().operation() == selected).findFirst()
            .ifPresent(getSelectionModel()::select);
    }

    private static TreeItem<Entry> createGroup(String name) {
        final var group = new TreeItem<>(new Entry(name, null));
        group.setExpanded(true);
        return group;
    }

    private static TreeItem<Entry> createItem(Operation operation) {
        return new TreeItem<>(new Entry(operation.tag(), operation));
    }

    /**
     * A row of the tree.
     *
     * @param tag       the name of the group, when it is the row of one
     * @param operation the endpoint, or null for the row of a group
     */
    public record Entry(String tag, Operation operation) {
    }

    private final class EntryCell extends TreeCell<Entry> {

        private EntryCell() {
            addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                final var operation = getItem() == null ? null : getItem().operation();
                if (operation == null) {
                    return;
                }
                if (event.getButton() == MouseButton.MIDDLE || event.getButton() == MouseButton.PRIMARY && event.isShortcutDown()) {
                    onOpenedInTab.accept(operation);
                    event.consume();
                } else if (event.getButton() == MouseButton.SECONDARY) {
                    // Its menu may open it elsewhere, so it is not opened here first
                    event.consume();
                }
            });
        }

        @Override
        protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            setText(null);
            setGraphic(null);
            setTooltip(null);
            setContextMenu(null);
            if (empty || entry == null) {
                return;
            }
            final var operation = entry.operation();
            if (operation == null) {
                setText(entry.tag());
                return;
            }
            final var path = new Label(operation.path());
            if (operation.deprecated()) {
                path.getStyleClass().add("hint");
            }
            final var row = new HBox(8, Nodes.smallMethodBadge(operation.method()), path);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
            setTooltip(new Tooltip(operation.method() + " " + operation.path() + (operation.summary().isBlank() ? "" : "\n" + operation.summary())));
            setContextMenu(createMenu(operation));
        }

        private ContextMenu createMenu(Operation operation) {
            final var inTab = new MenuItem("Open in a new tab");
            inTab.setOnAction(_ -> onOpenedInTab.accept(operation));
            final var beside = new MenuItem("Open side by side");
            beside.setOnAction(_ -> onOpenedBeside.accept(operation));
            final var toggle = new MenuItem();
            toggle.setOnAction(_ -> onFavoriteToggled.accept(operation));
            final var menu = new ContextMenu(inTab, beside, toggle);
            // The row stays the same when the endpoint becomes a favorite
            menu.setOnShowing(_ -> toggle.setText(endpoints.isFavorite(operation.key()) ? "Remove from favorites" : "Add to favorites"));
            return menu;
        }

    }

}
