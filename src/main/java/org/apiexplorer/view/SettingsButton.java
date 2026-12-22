package org.apiexplorer.view;

import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import lombok.Setter;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.service.SettingService;

/**
 * Opens the settings of the application.
 */
public class SettingsButton extends Button {

    /** Called after the settings are saved. */
    @Setter
    private Runnable onChanged = () -> { };

    public SettingsButton(SettingService settingService, ThemeManager themeManager) {
        super("Settings");
        setMinWidth(USE_PREF_SIZE);
        setOnAction(_ -> new SettingsDialog(getScene().getWindow(), settingService).showAndWait().ifPresent(changed -> {
            try {
                settingService.setAll(changed);
            } catch (ApiException exception) {
                final var alert = new Alert(Alert.AlertType.ERROR, exception.getMessage());
                alert.initOwner(getScene().getWindow());
                alert.setHeaderText("The settings could not be saved");
                alert.showAndWait();
                return;
            }
            themeManager.applySaved();
            onChanged.run();
        }));
    }

}
