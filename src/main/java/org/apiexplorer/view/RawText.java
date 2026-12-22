package org.apiexplorer.view;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import org.apiexplorer.http.ApiResponse;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.TextLines;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * An answer as a text. A small one can be selected letter by letter. A big one is a list of lines, because only the lines
 * in the window are drawn then.
 */
final class RawText extends BorderPane {

    private static final double LINE_HEIGHT = 20;
    private static final KeyCombination COPY = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);

    private final ApiResponse response;
    private final boolean large;
    /** Called when the number of the matches is known. */
    private final Runnable onSearched;
    private final TextArea area = new TextArea();
    private final ListView<String> list = new ListView<>();

    private String searched = "";
    private int count;
    private boolean opened;
    /** The lines of a big text, or null until they are read. */
    private TextLines lines;
    /** The line of each match, in their order. */
    private int[] matches = {};
    private Task<int[]> searching;

    RawText(ApiResponse response, boolean large, Runnable onSearched) {
        this.response = response;
        this.large = large;
        this.onSearched = onSearched;
        area.setEditable(false);
        area.getStyleClass().add("code");
        list.getStyleClass().addAll("code", "text-lines");
        // Without it, the height of each line would have to be measured
        list.setFixedCellSize(LINE_HEIGHT);
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        list.setCellFactory(_ -> new LineCell());
        list.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (COPY.match(event)) {
                Nodes.copy(copySelected());
                event.consume();
            }
        });
    }

    /**
     * How many matches there are, or -1 while they are looked for.
     */
    int count() {
        return count;
    }

    /**
     * Makes the text, the first time it is shown, and finds the first match in it.
     */
    void open(String text) {
        final var changed = !text.equals(searched);
        searched = text;
        if (!opened) {
            opened = true;
            load();
        } else if (changed) {
            search();
        }
    }

    /**
     * Selects the next or the previous match, and starts again from the other end after the last one.
     */
    void selectNext(boolean forward) {
        if (searched.isEmpty() || count <= 0) {
            return;
        }
        if (large) {
            selectNextLine(forward);
            return;
        }
        final var content = area.getText().toLowerCase(Locale.ROOT);
        final var selection = area.getSelection();
        var found = forward ? content.indexOf(searched, selection.getEnd()) : content.lastIndexOf(searched, selection.getStart() - 1);
        if (found < 0) {
            found = forward ? content.indexOf(searched) : content.lastIndexOf(searched);
        }
        area.selectRange(found, found + searched.length());
    }

    private void load() {
        if (!large) {
            area.setText(response.json() == null ? response.text() : Json.pretty(response.json()));
            setCenter(area);
            search();
            return;
        }
        final var progress = new ProgressIndicator();
        progress.setMaxSize(36, 36);
        setCenter(new StackPane(progress));
        count = -1;
        onSearched.run();
        Background.run(this::readLines, read -> {
            lines = read;
            list.setItems(FXCollections.observableList(read));
            setCenter(list);
            search();
        }, failure -> setCenter(new StackPane(Nodes.wrapped(failure, "failure"))));
    }

    private TextLines readLines() {
        if (response.json() == null) {
            return TextLines.of(response.text());
        }
        // The spaces and the new lines take about as much as the values
        return TextLines.of(response.json(), (int) Math.min(Integer.MAX_VALUE - 8L, response.body().length * 5L / 2));
    }

    private void search() {
        if (large) {
            searchLines();
            return;
        }
        final var content = area.getText().toLowerCase(Locale.ROOT);
        count = 0;
        for (int i = content.indexOf(searched); i >= 0 && !searched.isEmpty(); i = content.indexOf(searched, i + searched.length())) {
            count++;
        }
        area.deselect();
        area.positionCaret(0);
        onSearched.run();
        // The text scrolls to the match only after it is in the window
        Platform.runLater(() -> selectNext(true));
    }

    private void searchLines() {
        if (lines == null) {
            // It is searched as soon as it is read
            return;
        }
        Background.cancel(searching);
        final var text = searched;
        count = text.isEmpty() ? 0 : -1;
        onSearched.run();
        searching = Background.run(() -> lines.search(text), found -> {
            matches = found;
            count = found.length;
            list.getSelectionModel().clearSelection();
            list.refresh();
            onSearched.run();
            selectNextLine(true);
        }, _ -> onSearched.run());
    }

    private void selectNextLine(boolean forward) {
        if (matches.length == 0) {
            return;
        }
        final var current = list.getSelectionModel().getSelectedIndex();
        final var next = forward ? Arrays.stream(matches).filter(line -> line > current).findFirst().orElse(matches[0])
            : Arrays.stream(matches).filter(line -> line < current).max().orElse(matches[matches.length - 1]);
        list.getSelectionModel().clearAndSelect(next);
        list.scrollTo(Math.max(0, next - 3));
    }

    private String copySelected() {
        final var selected = list.getSelectionModel().getSelectedIndices();
        if (selected.isEmpty()) {
            return "";
        }
        final var first = selected.getFirst();
        final var last = selected.getLast();
        // The lines next to each other are copied as they were received, even when a long one was cut
        return last - first + 1 == selected.size() ? lines.text(first, last) : selected.stream().map(lines::get).collect(Collectors.joining("\n"));
    }

    private final class LineCell extends ListCell<String> {

        @Override
        protected void updateItem(String line, boolean empty) {
            super.updateItem(line, empty);
            setText(empty ? null : line);
            getStyleClass().remove("match");
            if (!empty && Arrays.binarySearch(matches, getIndex()) >= 0) {
                getStyleClass().add("match");
            }
        }

    }

}
