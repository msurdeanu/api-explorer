package org.apiexplorer.view;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.service.SettingService;

@RequiredArgsConstructor
public class ThemeManager {

    private static final String DARK = "DARK";

    private final SettingService settingService;

    public void applySaved() {
        apply(DARK.equals(settingService.get(SettingKey.THEME)));
    }

    private void apply(boolean toDark) {
        Application.setUserAgentStylesheet((toDark ? new PrimerDark() : new PrimerLight()).getUserAgentStylesheet());
    }

}
