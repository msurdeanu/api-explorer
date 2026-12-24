package org.apiexplorer.view;

import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;
import javafx.stage.FileChooser.ExtensionFilter;
import org.apiexplorer.domain.FileNames;
import org.apiexplorer.export.ExportTable;
import org.apiexplorer.export.TableFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/**
 * The button which saves a table in a file, and next to it what came out.
 */
final class ExportBar extends HBox {

    private static final ExtensionFilter EXCEL = new ExtensionFilter("Excel", "*" + TableFile.EXCEL);
    private static final ExtensionFilter CSV = new ExtensionFilter("CSV", "*" + TableFile.CSV);

    private final Label notice = Nodes.label("", "hint", "small");
    private final Button button = new Button("Export…");
    private final Supplier<String> name;
    private final Supplier<ExportTable> table;

    /**
     * @param name  what the table has in it, for the name of the file
     * @param table the columns and the rows which are shown now
     */
    ExportBar(Supplier<String> name, Supplier<ExportTable> table) {
        super(10);
        this.name = name;
        this.table = table;
        button.setTooltip(new Tooltip("Saves the rows and the columns which are shown, for Excel or as CSV"));
        button.getStyleClass().add(Styles.SMALL);
        button.setMinWidth(USE_PREF_SIZE);
        button.setOnAction(_ -> askAndSave());
        notice.setMinWidth(0);
        setMinWidth(USE_COMPUTED_SIZE);
        setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(notice, button);
    }

    /**
     * Forgets what came out, because another table is shown.
     */
    void clear() {
        showNotice("", false);
    }

    /**
     * Does the same as a click on the button.
     */
    void start() {
        button.fire();
    }

    void save(Path file) {
        final var saved = table.get();
        button.setDisable(true);
        showNotice("Saving…", false);
        Background.run(() -> TableFile.write(saved, file), cut -> {
            button.setDisable(false);
            final var count = saved.rows().size();
            showNotice(count + (count == 1 ? " row" : " rows") + " saved in " + file.getFileName()
                + (cut == 0 ? "" : ". Too long for Excel, so cut: " + cut + (cut == 1 ? " value" : " values")), cut > 0);
        }, failure -> {
            button.setDisable(false);
            showNotice(failure, true);
        });
    }

    private void askAndSave() {
        final var chooser = new FileChooser();
        chooser.getExtensionFilters().addAll(EXCEL, CSV);
        chooser.setInitialFileName(FileNames.create(name.get(), "response", List.of()) + TableFile.EXCEL);
        final var chosen = chooser.showSaveDialog(getScene().getWindow());
        if (chosen == null) {
            return;
        }
        final var file = chosen.toPath();
        if (TableFile.hasExtension(file, TableFile.EXCEL) || TableFile.hasExtension(file, TableFile.CSV)) {
            save(file);
            return;
        }
        final var named = file.resolveSibling(file.getFileName() + (chooser.getSelectedExtensionFilter() == CSV ? TableFile.CSV : TableFile.EXCEL));
        if (Files.exists(named)) {
            // The window has asked only about the name without the extension
            showNotice(named.getFileName() + " is already there. Choose it, to replace it.", true);
        } else {
            save(named);
        }
    }

    private void showNotice(String text, boolean important) {
        notice.setText(text);
        notice.setTooltip(text.isEmpty() ? null : new Tooltip(text));
        notice.getStyleClass().setAll("label", "small", important ? "failure" : "hint");
        Nodes.show(notice, !text.isEmpty());
    }

}
