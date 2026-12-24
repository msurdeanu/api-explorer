package org.apiexplorer.storage;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.SettingKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettingsFileTest {

    @TempDir
    private Path directory;
    private Path file;
    private SettingsFile settings;

    @BeforeEach
    void createSettings() {
        file = directory.resolve("settings.yaml");
        settings = new SettingsFile(new DataDirectory(directory));
    }

    @Test
    void hasNothingBeforeTheFirstSave() {
        assertThat(settings.read(SettingKey.THEME)).isEmpty();
        assertThat(settings.problem()).isEmpty();
        assertThat(file).doesNotExist();
    }

    @Test
    void writesSectionsAndKeys() {
        settings.write(new TreeMap<>(Map.of(SettingKey.RAW_VIEW, "false", SettingKey.TREE_VIEW, "true", SettingKey.PROXY, "")));
        settings.write(Map.of(SettingKey.THEME, "DARK"));
        settings.write(Map.of(SettingKey.PROXY, "http://proxy:8080"));

        assertThat(file).content().isEqualTo("""
            # The settings of API Explorer. They can also be changed by hand.
            views:
              tree: true
              raw: false
            network:
              proxy: http://proxy:8080
            appearance:
              theme: DARK
            """);
    }

    @Test
    void readsWhatIsWrittenByHandAndKeepsIt() throws IOException {
        Files.writeString(file, """
            \uFEFF# mine
            views:
              # never used
              raw: false # really
              tree: true
            comparison:
              ignored-fields:
                - timestamp
                - traceId

            # for later
            other: 007
            """);

        assertThat(settings.read(SettingKey.IGNORED_FIELDS)).contains("timestamp, traceId");
        settings.write(Map.of(SettingKey.RAW_VIEW, "true"));

        assertThat(file).content().isEqualTo("""
            # mine
            views:
              # never used
              raw: true # really
              tree: true
            comparison:
              ignored-fields:
                - timestamp
                - traceId

            # for later
            other: 007
            """);
    }

    @Test
    void doesNotReplaceAFileWithAMistake() throws IOException {
        settings.write(Map.of(SettingKey.THEME, "DARK"));
        Files.writeString(file, "views:\n  raw: [\n");

        assertThat(settings.read(SettingKey.THEME)).isEmpty();
        assertThat(settings.problem()).contains("settings.yaml", "line ");
        assertThatThrownBy(() -> settings.write(Map.of(SettingKey.THEME, "DARK"))).isInstanceOf(ApiException.class);
        assertThat(file).hasContent("views:\n  raw: [\n");

        Files.writeString(file, "appearance: {theme: DARK}\n");
        assertThat(settings.read(SettingKey.THEME)).contains("DARK");
        assertThat(settings.problem()).isEmpty();
    }

    @Test
    void usesTheDefaultsWhileTheFileCannotBeRead() throws IOException {
        Files.write(file, "# Bra\u00BAov\nappearance: {theme: DARK}\n".getBytes(StandardCharsets.ISO_8859_1));

        assertThat(settings.read(SettingKey.THEME)).isEmpty();
        assertThat(settings.problem()).contains("settings.yaml", "UTF-8");
        assertThatThrownBy(() -> settings.write(Map.of(SettingKey.THEME, "DARK"))).isInstanceOf(ApiException.class);

        Files.writeString(file, "# Brașov\nappearance: {theme: DARK}\n");
        assertThat(settings.read(SettingKey.THEME)).contains("DARK");
        assertThat(settings.problem()).isEmpty();
    }

    @Test
    void bringsTheOldSettingsOnce() throws IOException {
        final var old = Files.writeString(directory.resolve("settings.ini"), """
            ; a comment = 1
            [documents]
            recent = a\\nC:\\\\new
            [Views]
            raw = false
            [network]
            proxy =\s
            """);
        final var brought = new SettingsFile(new DataDirectory(directory));

        assertThat(brought.read(SettingKey.RAW_VIEW)).contains("false");
        assertThat(file).content().contains("raw: false").doesNotContain("recent");
        assertThat(new OldSettingsFile(new DataDirectory(directory)).read("documents", "recent")).contains("a\nC:\\new");

        Files.writeString(old, "[views]\nraw = true\n");
        assertThat(new SettingsFile(new DataDirectory(directory)).read(SettingKey.RAW_VIEW)).contains("false");
    }

}
