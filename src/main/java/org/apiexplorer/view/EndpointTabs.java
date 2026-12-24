package org.apiexplorer.view;

import javafx.css.PseudoClass;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import org.apiexplorer.openapi.Operation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The endpoints of an API which are open, each in its own tab. The tabs may be on two sides, to see two answers next to each
 * other. An endpoint which was only looked at leaves its place to the next one.
 */
final class EndpointTabs extends StackPane {

    private static final KeyCombination CLOSE = Command.shortcut(KeyCode.W);
    private static final KeyCombination REOPEN = Command.shortcut(KeyCode.T, KeyCombination.SHIFT_DOWN);
    /* The same on every system */
    private static final KeyCombination NEXT = new KeyCodeCombination(KeyCode.TAB, KeyCombination.CONTROL_DOWN);
    private static final KeyCombination PREVIOUS = new KeyCodeCombination(KeyCode.TAB, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN);
    private static final KeyCombination OTHER_SIDE = new KeyCodeCombination(KeyCode.F6);

    /** The side which the keys do not go to, while both are shown. */
    private static final PseudoClass INACTIVE = PseudoClass.getPseudoClass("inactive");
    private static final int MAX_CLOSED = 10;

    private final Function<Operation, EndpointView> factory;
    private final Consumer<EndpointView> onShown;
    private final SplitPane split = new SplitPane();
    private final List<TabPane> sides = List.of(new TabPane(), new TabPane());
    /** What the user has closed, the last one first, without the answers. */
    private final Deque<EndpointView> closed = new ArrayDeque<>();
    /** The side in use. */
    private TabPane active = sides.getFirst();
    /** Set while the tabs are changed, when a selection is only a step on the way. */
    private boolean changing;

    /**
     * @param factory makes the view of an endpoint
     * @param onShown called with the view in use when it is another one, or with null when there is none
     */
    EndpointTabs(Function<Operation, EndpointView> factory, Consumer<EndpointView> onShown) {
        this.factory = factory;
        this.onShown = onShown;
        sides.forEach(this::prepare);
        final var hint = Nodes.label("Choose an endpoint on the left, or press Ctrl+K to search for one.", "hint");
        hint.visibleProperty().bind(split.visibleProperty().not());
        getChildren().addAll(hint, split);
        arrange();
    }

    private void prepare(TabPane side) {
        side.getStyleClass().add("endpoint-tabs");
        side.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        side.setTabDragPolicy(TabPane.TabDragPolicy.REORDER);
        side.getSelectionModel().selectedItemProperty().addListener((_, before, selected) -> {
            // Only what is seen is in the window, because an answer may have thousands of nodes
            if (before != null) {
                before.setContent(null);
            }
            if (selected instanceof EndpointTab tab) {
                tab.setContent(tab.view);
            }
            if (!changing) {
                arrange();
            }
        });
        side.addEventFilter(MouseEvent.MOUSE_PRESSED, _ -> activate(side));
        side.focusWithinProperty().addListener((_, _, focused) -> {
            if (focused) {
                activate(side);
            }
        });
    }

    /**
     * The endpoint in use, or null.
     */
    EndpointView current() {
        final var tab = selected(active);
        return tab == null ? null : tab.view;
    }

    /**
     * Shows an endpoint, in the tab which it already has, or as it was when it was closed.
     */
    void open(Operation operation) {
        final var open = Stream.concat(Stream.ofNullable(selected(active)), Stream.concat(tabs(active), sides.stream().flatMap(EndpointTabs::tabs)))
            .filter(tab -> tab.view.operation() == operation).findFirst();
        if (open.isPresent()) {
            select(open.get());
            return;
        }
        final var before = closed.stream().filter(view -> view.operation() == operation).findFirst();
        before.ifPresent(closed::remove);
        final var unused = tabs(active).filter(tab -> !tab.view.isUsed()).findFirst();
        change(() -> {
            add(before.orElseGet(() -> factory.apply(operation)), active);
            unused.ifPresent(tab -> {
                active.getTabs().remove(tab);
                tab.view.close();
            });
        });
    }

    /**
     * Shows an endpoint in one more tab, even when it has one.
     */
    void openNew(Operation operation) {
        addPinned(factory.apply(operation), active);
    }

    /**
     * Shows an endpoint next to the one in use.
     */
    void openBeside(Operation operation) {
        final var side = other(active);
        tabs(side).filter(tab -> tab.view.operation() == operation).findFirst()
            .ifPresentOrElse(this::select, () -> addPinned(factory.apply(operation), side));
    }

    /**
     * Lets the keys go to the endpoint in use.
     */
    void focusCurrent() {
        active.requestFocus();
    }

    /**
     * Shows the endpoints as the settings say now.
     */
    void applySettings() {
        all().forEach(tab -> tab.view.applySettings());
        closed.forEach(EndpointView::applySettings);
    }

    /**
     * Gives up on everything, because the API will not be shown again.
     */
    void close() {
        all().forEach(tab -> tab.view.close());
    }

    private void close(EndpointTab tab) {
        change(() -> {
            tab.getTabPane().getTabs().remove(tab);
            remember(tab.view);
        });
        focusCurrent();
    }

    /**
     * What can be done with the tabs.
     */
    List<Command> commands() {
        final var found = new ArrayList<Command>();
        final var tab = selected(active);
        if (tab != null) {
            final var many = active.getTabs().size() > 1;
            if (many) {
                found.add(new Command(Command.TAB, "Next tab", () -> step(1)).withKeys(NEXT));
                found.add(new Command(Command.TAB, "Previous tab", () -> step(-1)).withKeys(PREVIOUS));
            }
            if (split.getItems().size() > 1) {
                found.add(new Command(Command.TAB, "Go to the other side", () -> focus(other(active))).withKeys(OTHER_SIDE));
            }
            if (many || split.getItems().size() > 1) {
                found.add(new Command(Command.TAB, moveText(), () -> move(tab)));
                found.add(new Command(Command.TAB, "Close the other tabs", () -> closeOthers(tab)));
            }
            found.add(new Command(Command.TAB, "Duplicate the tab", () -> duplicate(tab)).withHint("With what is filled in"));
            found.add(new Command(Command.TAB, "Duplicate the tab side by side", () -> duplicateBeside(tab)).withHint("With what is filled in"));
            found.add(new Command(Command.TAB, "Close the tab", () -> close(tab)).withKeys(CLOSE));
            all().filter(other -> other != tab).forEach(other -> found.add(new Command(Command.TAB, "Go to " + other.view.describe(), () -> {
                select(other);
                focusCurrent();
            })));
        }
        if (!closed.isEmpty()) {
            final var last = closed.getFirst();
            found.add(new Command(Command.TAB, "Reopen the closed tab", this::reopen).withKeys(REOPEN).withHint(last.describe()));
        }
        return found;
    }

    private void addPinned(EndpointView view, TabPane side) {
        view.pin();
        change(() -> add(view, side));
    }

    /**
     * Adds a tab after the one which is seen there.
     */
    private void add(EndpointView view, TabPane side) {
        final var tab = createTab(view);
        side.getTabs().add(side.getTabs().indexOf(selected(side)) + 1, tab);
        side.getSelectionModel().select(tab);
        active = side;
    }

    private void select(EndpointTab tab) {
        change(() -> {
            active = tab.getTabPane();
            active.getSelectionModel().select(tab);
        });
    }

    private void step(int count) {
        final var next = Math.floorMod(active.getTabs().indexOf(selected(active)) + count, active.getTabs().size());
        active.getSelectionModel().select(active.getTabs().get(next));
        focusCurrent();
    }

    private void focus(TabPane side) {
        side.requestFocus();
        activate(side);
    }

    private void move(EndpointTab tab) {
        final var target = other(tab.getTabPane());
        change(() -> {
            tab.view.pin();
            tab.getTabPane().getTabs().remove(tab);
            // In a new tab, because the old one may still be on its way out
            add(tab.view, target);
        });
        focusCurrent();
    }

    private String moveText() {
        return split.getItems().size() > 1 ? "Move the tab to the other side" : "Show the tab side by side";
    }

    private void duplicate(EndpointTab tab) {
        addPinned(copy(tab.view), tab.getTabPane());
    }

    private void duplicateBeside(EndpointTab tab) {
        tab.view.pin();
        addPinned(copy(tab.view), other(tab.getTabPane()));
    }

    private EndpointView copy(EndpointView view) {
        final var copy = factory.apply(view.operation());
        copy.copyFrom(view);
        return copy;
    }

    private void closeOthers(EndpointTab kept) {
        change(() -> all().filter(tab -> tab != kept).toList().forEach(tab -> {
            tab.getTabPane().getTabs().remove(tab);
            remember(tab.view);
        }));
    }

    private void remember(EndpointView view) {
        if (view.isUsed()) {
            closed.addFirst(view);
        }
        if (closed.size() > MAX_CLOSED) {
            closed.removeLast();
        }
        view.close();
    }

    private void reopen() {
        addPinned(closed.removeFirst(), active);
    }

    private EndpointTab createTab(EndpointView view) {
        final var tab = new EndpointTab(view);
        tab.setContextMenu(createMenu(tab));
        // By the user, with the button of the tab
        tab.setOnClosed(_ -> change(() -> remember(view)));
        return tab;
    }

    private ContextMenu createMenu(EndpointTab tab) {
        final var move = createItem("", () -> move(tab));
        final var others = createItem("Close the other tabs", () -> closeOthers(tab));
        final var menu = new ContextMenu(createItem("Duplicate the tab", () -> duplicate(tab)),
            createItem("Duplicate the tab side by side", () -> duplicateBeside(tab)), move, createItem("Close the tab", () -> close(tab)), others);
        menu.setOnShowing(_ -> {
            final var single = all().count() == 1;
            move.setText(moveText());
            move.setDisable(single);
            others.setDisable(single);
        });
        return menu;
    }

    private static MenuItem createItem(String text, Runnable action) {
        final var item = new MenuItem(text);
        item.setOnAction(_ -> action.run());
        return item;
    }

    private void activate(TabPane side) {
        if (active != side && !changing) {
            active = side;
            arrange();
        }
    }

    private void change(Runnable action) {
        changing = true;
        try {
            action.run();
        } finally {
            changing = false;
        }
        arrange();
    }

    /**
     * Shows only the sides which have something in them.
     */
    private void arrange() {
        final var filled = sides.stream().filter(side -> !side.getTabs().isEmpty()).toList();
        if (!filled.isEmpty() && !filled.contains(active)) {
            active = filled.getFirst();
        }
        changing = true;
        split.getItems().retainAll(filled);
        for (int i = 0; i < filled.size(); i++) {
            if (!split.getItems().contains(filled.get(i))) {
                split.getItems().add(i, filled.get(i));
                split.setDividerPositions(0.5);
            }
        }
        changing = false;
        split.setVisible(!filled.isEmpty());
        sides.forEach(side -> side.pseudoClassStateChanged(INACTIVE, side != active && filled.size() > 1));
        onShown.accept(current());
    }

    private TabPane other(TabPane side) {
        return side == sides.getFirst() ? sides.getLast() : sides.getFirst();
    }

    private Stream<EndpointTab> all() {
        return sides.stream().flatMap(EndpointTabs::tabs);
    }

    private static Stream<EndpointTab> tabs(TabPane side) {
        return side.getTabs().stream().map(EndpointTab.class::cast);
    }

    private static EndpointTab selected(TabPane side) {
        return (EndpointTab) side.getSelectionModel().getSelectedItem();
    }

    private static final class EndpointTab extends Tab {

        private final EndpointView view;

        private EndpointTab(EndpointView view) {
            this.view = view;
            final var summary = view.operation().summary();
            setGraphic(Nodes.smallMethodBadge(view.operation().method()));
            textProperty().bind(view.titleProperty());
            final var tooltip = new Tooltip();
            tooltip.textProperty().bind(view.titleProperty().map(_ -> view.describe() + (summary.isBlank() ? "" : "\n" + summary)));
            tooltip.setWrapText(true);
            tooltip.setMaxWidth(600);
            setTooltip(tooltip);
        }

    }

}
