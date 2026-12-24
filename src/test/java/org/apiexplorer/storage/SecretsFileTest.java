package org.apiexplorer.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SecretsFileTest {

    @TempDir
    private Path directory;

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void keepsTheSecretsEncrypted() throws IOException {
        create().write(Map.of("a", "pa$$ și", "b", "x".repeat(10_000)));

        assertThat(directory.resolve("secrets.yaml")).content().doesNotContain("pa$$", "xxxx");
        assertThat(create().readAll()).isEqualTo(Map.of("a", "pa$$ și", "b", "x".repeat(10_000)));

        final var changes = new HashMap<String, String>();
        changes.put("b", null);
        create().write(changes);
        assertThat(create().readAll()).isEqualTo(Map.of("a", "pa$$ și"));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void leavesOutWhatCannotBeDecrypted() throws IOException {
        create().write(Map.of("a", "1"));
        final var file = directory.resolve("secrets.yaml");
        Files.writeString(file, Files.readString(file) + "b: AAAA\nc: \"?\"\n");
        assertThat(create().readAll()).isEqualTo(Map.of("a", "1"));

        Files.writeString(file, "broken: [");
        assertThat(create().readAll()).isEmpty();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void doesNotLoseWhatItCannotRead() throws IOException {
        create().write(Map.of("a", "1"));
        final var file = directory.resolve("secrets.yaml");
        final var written = Files.readString(file);
        Files.writeString(file, written + "b: AAAA\n");

        // Encrypted by another user, who may use the same file
        create().write(Map.of("c", "3"));
        assertThat(file).content().startsWith(written + "b: AAAA\nc: ");

        Files.writeString(file, written + "broken: [");
        create().write(Map.of("d", "4"));
        assertThat(create().readAll()).isEqualTo(Map.of("d", "4"));
        assertThat(directory.resolve("secrets.yaml.broken")).hasContent(written + "broken: [");
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void keepsTheChangesOfAnotherWindow() {
        create().write(Map.of("a", "1", "b", "2"));
        final var first = create();
        final var second = create();
        assertThat(first.readAll()).isEqualTo(second.readAll());

        first.write(Map.of("a", "new", "c", "3"));
        assertThat(second.read("a")).isEqualTo("new");
        second.write(Map.of("b", "changed"));

        assertThat(first.readAll()).isEqualTo(Map.of("a", "new", "b", "changed", "c", "3"));
        assertThat(create().readAll()).isEqualTo(first.readAll());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void takesOverTheOldFile() throws IOException {
        final var key = "C:\\" + "a long folder\\".repeat(18) + "ș: #1|orders|test";
        create().write(Map.of(key, "1"));
        final var file = directory.resolve("secrets.yaml");
        final var encrypted = Files.readString(file).strip().replaceFirst("^.*: ", "");
        Files.delete(file);
        final var old = Files.writeString(directory.resolve("secrets.json"), "{\n  \"" + key.replace("\\", "\\\\") + "\" : \"" + encrypted + "\"\n}");

        assertThat(create().readAll()).isEqualTo(Map.of(key, "1"));
        assertThat(old).doesNotExist();
        assertThat(create().readAll()).isEqualTo(Map.of(key, "1"));
    }

    @Test
    void writesNothingWhenItCannotEncrypt() {
        final var secrets = new SecretsFile(new DataDirectory(directory), new SecretCipher() {
            @Override
            public boolean isAvailable() {
                return false;
            }
        });
        secrets.write(Map.of("a", "1"));

        assertThat(secrets.read("a")).isEqualTo("1");
        assertThat(directory).isEmptyDirectory();
    }

    private SecretsFile create() {
        return new SecretsFile(new DataDirectory(directory), new SecretCipher());
    }

}
