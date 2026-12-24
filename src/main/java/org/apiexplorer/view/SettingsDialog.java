package org.apiexplorer.view;

import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.http.ProxyAddress;
import org.apiexplorer.service.SettingService;

import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The page with the settings. Its result is the value of each setting on it, and nothing is changed until OK.
 */
final class SettingsDialog extends Dialog<Map<SettingKey, String>> {

    private static final double COLUMN_WIDTH = 400;
    private static final String DARK = "DARK";
    private static final String LIGHT = "LIGHT";

    private final Map<SettingKey, CheckBox> switches = new EnumMap<>(SettingKey.class);
    private final CheckBox dark = new CheckBox("Dark theme");
    private final TextField proxy = new TextField();
    private final TextField ignoredFields = new TextField();
    private final Label problem = Nodes.wrapped("", "failure");

    SettingsDialog(Window owner, SettingService settings) {
        initOwner(owner);
        setTitle("Settings");
        setHeaderText(null);
        proxy.setPromptText("http://proxy.company.com:8080");
        ignoredFields.setPromptText("timestamp, traceId");

        final var content = new VBox(16, new HBox(32, createResponseColumn(), createApplicationColumn()),
            Nodes.wrapped("Saved in " + settings.file(), "hint", "small"), problem);
        problem.setMinHeight(Region.USE_PREF_SIZE);
        getDialogPane().setContent(content);
        // The theme has a narrow limit for the dialogs
        getDialogPane().setMaxWidth(Double.MAX_VALUE);
        getDialogPane().setMinWidth(2 * COLUMN_WIDTH + 80);
        final var defaults = new ButtonType("Defaults", ButtonBar.ButtonData.LEFT);
        getDialogPane().getButtonTypes().addAll(defaults, ButtonType.OK, ButtonType.CANCEL);

        switches.forEach((key, box) -> box.setSelected(settings.isOn(key)));
        dark.setSelected(DARK.equals(settings.get(SettingKey.THEME)));
        proxy.setText(settings.get(SettingKey.PROXY));
        ignoredFields.setText(settings.get(SettingKey.IGNORED_FIELDS));
        problem.setText(settings.problem());

        getDialogPane().lookupButton(defaults).addEventFilter(ActionEvent.ACTION, event -> {
            showDefaults();
            event.consume();
        });
        getDialogPane().lookupButton(ButtonType.OK).addEventFilter(ActionEvent.ACTION, event -> {
            problem.setText(settings.problem().isEmpty() ? findProblem() : settings.problem());
            if (!problem.getText().isEmpty()) {
                event.consume();
            }
        });
        setResultConverter(button -> ButtonType.OK.equals(button) ? read() : null);
    }

    private VBox createResponseColumn() {
        return createColumn(
            createSection("Tabs of a response",
                createSwitch(SettingKey.TABLE_VIEW, "Table"),
                createSwitch(SettingKey.TREE_VIEW, "Tree"),
                createSwitch(SettingKey.RAW_VIEW, "Raw"),
                createSwitch(SettingKey.HEADERS_VIEW, "Headers"),
                createSwitch(SettingKey.REQUEST_VIEW, "Request, as a curl command"),
                Nodes.wrapped("A response which is not JSON is always shown as text.", "hint", "small")),
            createSection("Table",
                createSwitch(SettingKey.TABLE_OUTLINE, "Parts of the model on the left"),
                createSwitch(SettingKey.TABLE_DETAILS, "Details of the chosen record on the right"),
                createSwitch(SettingKey.TABLE_GROUP_COLUMNS, "Objects inside the records as groups of columns"),
                createSwitch(SettingKey.TABLE_HIDE_EMPTY_COLUMNS, "Hide the columns without values")),
            createSection("Request",
                createSwitch(SettingKey.BODY_AS_FORM, "Start the body as a form, not as JSON")));
    }

    private VBox createApplicationColumn() {
        return createColumn(
            createSection("Window", dark,
                createSwitch(SettingKey.RESPONSE_ON_THE_RIGHT, "Response next to the request, not under it"),
                createSwitch(SettingKey.OPEN_LAST_DOCUMENT, "Open the last API at start")),
            createSection("Memory",
                createSwitch(SettingKey.KEEP_RESPONSES, "Keep the responses of the other endpoints"),
                Nodes.wrapped("When it is off, only the responses you see and the last one stay in memory.", "hint", "small")),
            createSection("Network",
                Nodes.label("Proxy"), proxy,
                Nodes.wrapped("When it is empty, the one of the operating system counts. This computer is always reached directly.", "hint", "small"),
                createSwitch(SettingKey.TRUST_ALL_CERTIFICATES, "Trust all certificates (only for test servers)")),
            createSection("Comparison",
                Nodes.label("Ignored fields, separated by commas"), ignoredFields));
    }

    private static VBox createColumn(Node... sections) {
        final var column = new VBox(20, sections);
        column.setPrefWidth(COLUMN_WIDTH);
        return column;
    }

    private static VBox createSection(String title, Node... content) {
        final var section = new VBox(8, Nodes.label(title, "section-title"));
        section.getChildren().addAll(content);
        return section;
    }

    private CheckBox createSwitch(SettingKey key, String text) {
        final var box = new CheckBox(text);
        switches.put(key, box);
        return box;
    }

    private void showDefaults() {
        switches.forEach((key, box) -> box.setSelected(Boolean.parseBoolean(key.getDefaultValue())));
        dark.setSelected(DARK.equals(SettingKey.THEME.getDefaultValue()));
        proxy.setText(SettingKey.PROXY.getDefaultValue());
        ignoredFields.setText(SettingKey.IGNORED_FIELDS.getDefaultValue());
    }

    /**
     * What is wrong with the choices, or an empty text.
     */
    private String findProblem() {
        if (Stream.of(SettingKey.TABLE_VIEW, SettingKey.TREE_VIEW, SettingKey.RAW_VIEW).noneMatch(key -> switches.get(key).isSelected())) {
            return "Leave at least one of Table, Tree and Raw, to see the responses.";
        }
        try {
            readProxy();
            return "";
        } catch (ApiException exception) {
            return exception.getMessage();
        }
    }

    private String readProxy() {
        return proxy.getText().isBlank() ? "" : ProxyAddress.parse(proxy.getText()).toString();
    }

    private Map<SettingKey, String> read() {
        final var values = new EnumMap<SettingKey, String>(SettingKey.class);
        switches.forEach((key, box) -> values.put(key, String.valueOf(box.isSelected())));
        values.put(SettingKey.THEME, dark.isSelected() ? DARK : LIGHT);
        values.put(SettingKey.PROXY, readProxy());
        values.put(SettingKey.IGNORED_FIELDS, ignoredFields.getText().strip());
        return values;
    }

}
