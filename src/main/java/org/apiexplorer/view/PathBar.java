package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.function.Consumer;

/**
 * The place where the user writes a JSONPath, to find values anywhere in the answer.
 */
final class PathBar extends HBox {

    private static final String HELP = """
        $.items[*].customer.name     a value of each item
        $.items[0]     $.items[-1]     $.items[0:10]     by position
        $..id     at any depth
        $.items[?@.status == 'FAILED' && @.total > 100]     only some of them
        $.items[?@.error]     those which have it
        $.items[?search(@.name, '^An')]     by a regular expression
        $.items[?length(@.lines) == 0]     by size""";

    private final TextField field = new TextField();
    private final Label notice = Nodes.label("", "hint", "small");

    /**
     * @param onChanged called for each change of the user
     * @param onFind    called when the user wants to see what the expression finds
     */
    PathBar(Consumer<String> onChanged, Consumer<String> onFind) {
        super(10);
        field.setPromptText("$.items[?@.status == 'FAILED'].customer");
        field.setTooltip(new Tooltip(HELP));
        field.setMinWidth(160);
        field.getStyleClass().add("code");
        field.textProperty().addListener((_, _, text) -> onChanged.accept(text));
        field.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                onFind.accept(field.getText());
                event.consume();
            }
        });
        final var button = new Button("Find");
        button.getStyleClass().add(Styles.SMALL);
        button.setMinWidth(USE_PREF_SIZE);
        button.setOnAction(_ -> onFind.accept(field.getText()));
        HBox.setHgrow(field, Priority.ALWAYS);
        notice.setMinWidth(0);
        getChildren().addAll(field, button, notice);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("path-bar");
        showNotice("", false);
    }

    void show(String expression) {
        field.setText(expression);
    }

    /**
     * Lets the user write.
     *
     * @param suggestion what to start from when nothing is written yet
     */
    void start(String suggestion) {
        if (field.getText().isBlank()) {
            field.setText(suggestion);
        }
        field.requestFocus();
        field.end();
    }

    void showNotice(String text, boolean failure) {
        notice.setText(text);
        notice.setTooltip(text.isEmpty() ? null : new Tooltip(text));
        notice.getStyleClass().setAll("label", "small", failure ? "failure" : "hint");
        Nodes.show(notice, !text.isEmpty());
    }

}
