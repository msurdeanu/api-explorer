package org.apiexplorer.view;

import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.Duration;

/**
 * The place where the user writes the conditions on the columns of a table.
 */
final class FilterBar extends HBox {

    private static final Duration DELAY = Duration.millis(400);
    /** A longer value is not one to filter by. */
    private static final int MAX_VALUE = 100;
    private static final String HELP = """
        status = FAILED, total > 100     all of them must be true
        =  !=  >  >=  <  <=     numbers, texts and dates such as 2026-12-31
        name ~ ann     has the text in it
        note = ""     is empty or missing
        address.city = Cluj     inside an object or a list""";

    private final TextField field = new TextField();
    private final Label problem = Nodes.label("", "failure", "small");
    private final PauseTransition delay = new PauseTransition(DELAY);
    private final Runnable onChanged;

    /**
     * @param onChanged called when the user has finished writing
     */
    FilterBar(Runnable onChanged) {
        super(10);
        this.onChanged = onChanged;
        field.setPromptText("Filter by columns: status = FAILED, total > 100");
        field.setTooltip(new Tooltip(HELP));
        field.setMinWidth(120);
        field.textProperty().addListener((_, _, _) -> delay.playFromStart());
        field.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                finish();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE && !field.getText().isEmpty()) {
                clear();
                event.consume();
            }
        });
        delay.setOnFinished(_ -> onChanged.run());
        HBox.setHgrow(field, Priority.ALWAYS);
        problem.setMinWidth(0);
        getChildren().addAll(field, problem);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("filter-bar");
        showProblem("");
    }

    /**
     * Whether a condition can have this value. A field with a single line cannot have the end of a line in it.
     */
    static boolean canWrite(String value) {
        return value.length() <= MAX_VALUE && value.chars().noneMatch(Character::isISOControl);
    }

    String text() {
        return field.getText();
    }

    /**
     * Shows the conditions of another table, which is not a change of the user.
     */
    void show(String text) {
        field.setText(text);
        delay.stop();
    }

    void showProblem(String text) {
        problem.setText(text);
        Nodes.show(problem, !text.isEmpty());
    }

    void clear() {
        field.clear();
        finish();
    }

    /**
     * Adds a condition to those which are already there.
     */
    void add(String condition) {
        append(condition);
        finish();
    }

    /**
     * Writes the beginning of a condition, for the user to go on.
     */
    void start(String condition) {
        append(condition);
        delay.stop();
        field.requestFocus();
        field.end();
    }

    /**
     * Lets the user write.
     */
    void start() {
        field.requestFocus();
        field.end();
    }

    private void append(String condition) {
        final var before = field.getText().strip().replaceFirst("\\s*,$", "");
        field.setText(before.isEmpty() ? condition : before + ", " + condition);
    }

    private void finish() {
        delay.stop();
        onChanged.run();
    }

}
