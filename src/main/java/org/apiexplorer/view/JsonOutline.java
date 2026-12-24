package org.apiexplorer.view;

import javafx.collections.ObservableList;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import org.apiexplorer.json.JsonShape;

import java.util.function.Consumer;

/**
 * The parts of the model of an answer. A click on one shows all its records.
 */
final class JsonOutline extends TreeView<JsonShape> {

    /** Set while a part is selected by the application, not by the user. */
    private boolean selecting;

    JsonOutline(JsonShape model, Consumer<JsonShape> onSelected) {
        getStyleClass().add("outline");
        final var root = new Item(model);
        root.setExpanded(true);
        setRoot(root);
        setCellFactory(_ -> new ShapeCell());
        getSelectionModel().selectedItemProperty().addListener((_, _, item) -> {
            if (!selecting && item != null) {
                onSelected.accept(item.getValue());
            }
        });
    }

    /**
     * @param shape null when what is shown is not a part of the model
     */
    void select(JsonShape shape) {
        if (shape == null) {
            getSelectionModel().clearSelection();
            return;
        }
        TreeItem<JsonShape> item = getRoot();
        for (final var part : shape.trail()) {
            item.setExpanded(true);
            item = item.getChildren().stream().filter(child -> child.getValue() == part).findFirst().orElse(item);
        }
        selecting = true;
        getSelectionModel().select(item);
        selecting = false;
    }

    /**
     * Its children are made when it is opened.
     */
    private static final class Item extends TreeItem<JsonShape> {

        private boolean filled;

        private Item(JsonShape shape) {
            super(shape);
        }

        @Override
        public boolean isLeaf() {
            return getValue().children().isEmpty();
        }

        @Override
        public ObservableList<TreeItem<JsonShape>> getChildren() {
            if (!filled) {
                filled = true;
                super.getChildren().setAll(getValue().children().stream().map(Item::new).toList());
            }
            return super.getChildren();
        }

    }

    private static final class ShapeCell extends TreeCell<JsonShape> {

        @Override
        protected void updateItem(JsonShape shape, boolean empty) {
            super.updateItem(shape, empty);
            setGraphic(null);
            setText(null);
            if (!empty && shape != null) {
                setText((shape.name().isEmpty() ? "Response" : shape.name()) + (shape.isList() ? "  (" + shape.size() + ")" : ""));
            }
        }

    }

}
