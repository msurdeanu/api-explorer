package org.apiexplorer.service;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.storage.SettingsFile;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

@RequiredArgsConstructor
public class SettingService {

    private final SettingsFile settingsFile;

    public String get(SettingKey key) {
        return settingsFile.read(key).orElse(key.getDefaultValue());
    }

    /**
     * A setting which is on or off. What is neither of them, after a change by hand, counts as the default.
     */
    public boolean isOn(SettingKey key) {
        final var value = get(key).toLowerCase(Locale.ROOT);
        return "true".equals(value) || !"false".equals(value) && Boolean.parseBoolean(key.getDefaultValue());
    }

    public void set(SettingKey key, String value) {
        setAll(Map.of(key, value));
    }

    public void setAll(Map<SettingKey, String> values) {
        settingsFile.write(values);
    }

    /**
     * What is wrong with the file of the settings, or an empty text. Until it is corrected, the defaults count and nothing
     * can be saved.
     */
    public String problem() {
        return settingsFile.problem();
    }

    /**
     * Where the settings are kept.
     */
    public Path file() {
        return settingsFile.path();
    }

}
