package org.apiexplorer.service;

import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.SettingsFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SettingServiceTest {

    @TempDir
    private Path directory;
    private SettingService settings;

    @BeforeEach
    void createService() {
        settings = new SettingService(new SettingsFile(new DataDirectory(directory)));
    }

    @Test
    void remembersWhatIsTurnedOff() throws IOException {
        assertThat(settings.isOn(SettingKey.RAW_VIEW)).isTrue();
        assertThat(settings.isOn(SettingKey.TRUST_ALL_CERTIFICATES)).isFalse();

        settings.set(SettingKey.RAW_VIEW, "false");

        assertThat(settings.isOn(SettingKey.RAW_VIEW)).isFalse();
        assertThat(settings.isOn(SettingKey.TREE_VIEW)).isTrue();
        assertThat(Files.readAllLines(settings.file())).contains("views:", "  raw: false");
    }

    @Test
    void usesTheDefaultForAMistakeMadeByHand() throws IOException {
        Files.writeString(settings.file(), "views:\n  raw: nope\n  tree: FALSE\nnetwork:\n  trust-all-certificates: yes\n");

        assertThat(settings.isOn(SettingKey.RAW_VIEW)).isTrue();
        assertThat(settings.isOn(SettingKey.TREE_VIEW)).isFalse();
        assertThat(settings.isOn(SettingKey.TRUST_ALL_CERTIFICATES)).isFalse();
    }

}
