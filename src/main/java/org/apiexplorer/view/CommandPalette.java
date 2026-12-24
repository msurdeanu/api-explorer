package org.apiexplorer.view;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.apiexplorer.openapi.Operation;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * A field over the window, in which the user writes what to do, and under it what can be done now. It also finds the
 * endpoints. Everything in it has a place in the window too.
 */
final class CommandPalette extends StackPane {

    static final int MAX_ENDPOINTS = 50;
    private static final int MAX_ROWS = 12;
    private static final double ROW_HEIGHT = 34;

    private final Supplier<List<Command>> commands;
    private final Supplier<List<Operation>> operations;
    private final Consumer<Operation> onOpen;
    private final TextField field = new TextField();
    private final ListView<Command> list = new ListView<>();
    private final VBox box = new VBox(field, list);
    /** Those which were possible when it was opened. */
    private List<Command> available = List.of();
    /** The first row which is seen. */
    private int top;
    /** Where the keys went before, to go there again. */
    private Node focusedBefore;

    /**
     * @param commands   what can be done now, besides opening an endpoint
     * @param operations the endpoints which can be opened
     */
    CommandPalette(Supplier<List<Command>> commands, Supplier<List<Operation>> operations, Consumer<Operation> onOpen) {
        this.commands = commands;
        this.operations = operations;
        this.onOpen = onOpen;
        field.setPromptText("What to do, or which endpoint to open");
        field.textProperty().addListener((_, _, text) -> fill(text));
        list.setFixedCellSize(ROW_HEIGHT);
        list.setFocusTraversable(false);
        list.setPlaceholder(Nodes.label("Nothing matches.", "hint"));
        list.setCellFactory(_ -> new CommandCell());
        box.getStyleClass().add("palette");
        box.setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        getStyleClass().add("palette-glass");
        setAlignment(Pos.TOP_CENTER);
        getChildren().add(box);
        addEventFilter(KeyEvent.KEY_PRESSED, this::handleKey);
        setOnMousePressed(event -> {
            // Next to it
            if (event.getTarget() == this) {
                close();
            }
        });
        // It lies over the window, and does not count when the rest is placed
        setManaged(false);
        setVisible(false);
    }

    boolean isOpen() {
        return isVisible();
    }

    void open() {
        focusedBefore = getScene().getFocusOwner();
        available = commands.get();
        field.clear();
        fill("");
        setVisible(true);
        toFront();
        field.requestFocus();
    }

    void close() {
        setVisible(false);
        if (focusedBefore != null && focusedBefore.getScene() == getScene()) {
            focusedBefore.requestFocus();
        }
        focusedBefore = null;
    }

    /**
     * What is shown for a text. The commands named by it come first, then the endpoints, then the other commands which match.
     */
    List<Command> find(String text) {
        if (text.isBlank()) {
            return available;
        }
        final var words = List.of(text.strip().toLowerCase(Locale.ROOT).split("\\s+"));
        final var matching = available.stream().filter(command -> command.matches(words)).toList();
        final var named = matching.stream().filter(command -> command.startsWith(words));
        final var others = matching.stream().filter(command -> !command.startsWith(words));
        final var endpoints = operations.get().stream().filter(operation -> operation.matches(text)).limit(MAX_ENDPOINTS)
            .map(operation -> Command.open(operation, () -> onOpen.accept(operation)));
        return Stream.of(named, endpoints, others).flatMap(found -> found).toList();
    }

    private void fill(String text) {
        final var found = find(text);
        list.getItems().setAll(found);
        list.setPrefHeight(Math.clamp(found.size(), 1, MAX_ROWS) * ROW_HEIGHT + 2);
        top = 0;
        list.scrollTo(top);
        // Without a text, a key pressed too much must not do anything
        if (text.isBlank()) {
            list.getSelectionModel().clearSelection();
        } else {
            list.getSelectionModel().selectFirst();
        }
    }

    private void handleKey(KeyEvent event) {
        switch (event.getCode()) {
            case ESCAPE -> close();
            case ENTER -> run(list.getSelectionModel().getSelectedItem());
            case DOWN -> move(1);
            case UP -> move(-1);
            case PAGE_DOWN -> move(MAX_ROWS - 1);
            case PAGE_UP -> move(1 - MAX_ROWS);
            case TAB -> {
                // The rest of the window waits
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    private void move(int rows) {
        final var count = list.getItems().size();
        if (count == 0) {
            return;
        }
        final var next = list.getSelectionModel().getSelectedIndex() + rows;
        // One more step at an end goes to the other end
        final var around = Math.abs(rows) == 1 && (next < 0 || next >= count);
        final var row = around ? (rows > 0 ? 0 : count - 1) : Math.clamp(next, 0, count - 1);
        list.getSelectionModel().clearAndSelect(row);
        top = Math.clamp(top, Math.max(0, row - MAX_ROWS + 1), row);
        list.scrollTo(top);
    }

    private void run(Command command) {
        if (command != null) {
            close();
            command.action().run();
        }
    }

    private final class CommandCell extends ListCell<Command> {

        private CommandCell() {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && !isEmpty()) {
                    run(getItem());
                }
            });
        }

        @Override
        protected void updateItem(Command command, boolean empty) {
            super.updateItem(command, empty);
            setText(null);
            setGraphic(empty || command == null ? null : createRow(command));
        }

        private static HBox createRow(Command command) {
            final var category = command.endpoint() ? Nodes.smallMethodBadge(command.category()) : Nodes.badge(command.category(), "hint", "small");
            final var place = new HBox(category);
            place.getStyleClass().add("palette-category");
            place.setMinWidth(USE_PREF_SIZE);
            final var hint = Nodes.label(command.hint(), "hint", "small");
            hint.setMinWidth(0);
            final var row = new HBox(8, place, Nodes.label(command.name()), hint, Nodes.space());
            if (command.keys() != null) {
                row.getChildren().add(Nodes.badge(command.keys().getDisplayText(), "hint", "small"));
            }
            row.setAlignment(Pos.CENTER_LEFT);
            place.setAlignment(Pos.CENTER_LEFT);
            // The hint is cut before the list becomes wider than the palette
            row.setMinWidth(0);
            row.setPrefWidth(0);
            return row;
        }

    }

}
