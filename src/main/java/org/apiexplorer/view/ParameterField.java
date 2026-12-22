package org.apiexplorer.view;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.FileChooser;
import lombok.Getter;
import org.apiexplorer.openapi.Parameter;
import org.apiexplorer.openapi.ValueKind;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Where the user writes the value of a parameter. An empty one is not sent.
 */
final class ParameterField {

    private static final String FILE_SEPARATOR = ";";

    @Getter
    private final Parameter parameter;
    @Getter
    private final Node node;
    @Getter
    private final TextInputControl input;

    ParameterField(Parameter parameter) {
        this.parameter = parameter;
        final var options = "boolean".equals(parameter.type()) ? List.of("true", "false") : parameter.options();
        final var file = parameter.kind() == ValueKind.FILE || parameter.kind() == ValueKind.FILE_LIST;
        if (!options.isEmpty()) {
            final var choice = new ComboBox<String>();
            // Editable, because a test may need a value which is not allowed
            choice.setEditable(true);
            choice.getItems().add("");
            choice.getItems().addAll(options);
            choice.setMaxWidth(Double.MAX_VALUE);
            input = choice.getEditor();
            node = choice;
        } else if (parameter.kind() == ValueKind.JSON) {
            final var area = new TextArea();
            area.setPrefRowCount(3);
            area.getStyleClass().add("code");
            input = area;
            node = area;
        } else {
            input = new TextField();
            node = file ? createFileRow() : input;
        }
        input.setPromptText(createPrompt());
        if (parameter.required()) {
            input.setText(parameter.example());
        }
        if (node instanceof ComboBox<?> choice) {
            // Else the box puts back its own value, which is empty, when it loses the focus
            input.textProperty().addListener((_, _, text) -> setValue(choice, text));
            setValue(choice, input.getText());
        }
    }

    /**
     * The values to send, or none when the field is empty.
     */
    List<String> values() {
        final var text = input.getText() == null ? "" : input.getText();
        if (text.isBlank()) {
            return List.of();
        }
        return switch (parameter.kind()) {
            case LIST -> split(text, ",");
            case FILE_LIST -> split(text, FILE_SEPARATOR);
            case FILE -> List.of(text.strip());
            default -> List.of(text);
        };
    }

    private HBox createFileRow() {
        final var browse = new Button("Browse…");
        browse.setMinWidth(90);
        browse.setOnAction(_ -> {
            final var chooser = new FileChooser();
            final var window = browse.getScene().getWindow();
            final var files = parameter.kind() == ValueKind.FILE_LIST
                ? chooser.showOpenMultipleDialog(window)
                : single(chooser.showOpenDialog(window));
            if (files != null) {
                input.setText(files.stream().map(File::getPath).collect(Collectors.joining(FILE_SEPARATOR)));
            }
        });
        HBox.setHgrow(input, Priority.ALWAYS);
        return new HBox(8, input, browse);
    }

    private String createPrompt() {
        final var example = parameter.example().isEmpty() ? "" : "e.g. " + parameter.example();
        return switch (parameter.kind()) {
            case LIST -> example.isEmpty() ? "Values separated by commas" : example;
            case FILE, FILE_LIST -> "Path of the file";
            default -> example;
        };
    }

    @SuppressWarnings("unchecked")
    private static void setValue(ComboBox<?> choice, String text) {
        ((ComboBox<String>) choice).setValue(text);
    }

    private static List<File> single(File file) {
        return file == null ? null : List.of(file);
    }

    private static List<String> split(String text, String separator) {
        return Arrays.stream(text.split(separator)).map(String::strip).filter(value -> !value.isEmpty()).toList();
    }

}
