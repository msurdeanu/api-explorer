package org.apiexplorer.storage;

import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The file {@code secrets.yaml}, with an encrypted text for each environment. Where nothing can encrypt them, the secrets
 * are kept only in memory.
 */
@Slf4j
public class SecretsFile {

    private final Path file;
    /** The same, as it was written by an older version. */
    private final Path oldFile;
    private final SecretCipher cipher;
    /** What was read last, to decrypt it again only after a change. */
    private String text;
    /** The same, by the environment. */
    private Map<String, Object> encrypted = Map.of();
    private Map<String, String> secrets = Map.of();
    private String problem = "";

    public SecretsFile(DataDirectory dataDirectory, SecretCipher cipher) {
        file = dataDirectory.resolve("secrets.yaml");
        oldFile = dataDirectory.resolve("secrets.json");
        this.cipher = cipher;
    }

    /**
     * Whether the secrets are still there after the application is closed.
     */
    public boolean isPersistent() {
        return cipher.isAvailable();
    }

    /**
     * The secret of an environment, or null.
     */
    public synchronized String read(String key) {
        return readAll().get(key);
    }

    /**
     * All of them. While the file cannot be read, those which are known from before.
     */
    public synchronized Map<String, String> readAll() {
        try {
            load();
            problem = "";
        } catch (ApiException exception) {
            if (!exception.getMessage().equals(problem)) {
                log.warn("The secrets could not be read from {}.", file, exception);
            }
            problem = exception.getMessage();
        }
        return secrets;
    }

    /**
     * Changes some of the secrets. The others stay as they are in the file, also those which cannot be decrypted here.
     *
     * @param changes the new texts. Null forgets one
     */
    public synchronized void write(Map<String, String> changes) {
        try {
            load();
        } catch (ApiException exception) {
            // The copy can still be corrected by hand. Without a copy, nothing is written
            TextFiles.keepBroken(file);
            log.warn("The secrets could not be read. They are kept in {}.broken", file, exception);
        }
        final var changedTexts = new LinkedHashMap<>(encrypted);
        final var changedSecrets = new LinkedHashMap<>(secrets);
        changes.forEach((key, secret) -> {
            if (secret == null) {
                changedTexts.remove(key);
                changedSecrets.remove(key);
            } else if (!secret.equals(changedSecrets.put(key, secret)) && cipher.isAvailable()) {
                changedTexts.put(key, Base64.getEncoder().encodeToString(cipher.encrypt(secret.getBytes(StandardCharsets.UTF_8))));
            }
        });
        if (!changedTexts.equals(encrypted)) {
            final var changed = YamlText.update(null, changedTexts);
            TextFiles.write(file, changed);
            text = changed;
            encrypted = changedTexts;
        }
        secrets = changedSecrets;
    }

    /**
     * Reads the file again when it was changed, for instance by another window of the application.
     */
    private void load() {
        if (!cipher.isAvailable()) {
            return;
        }
        final var current = readText();
        if (!Objects.equals(current, text)) {
            encrypted = current == null ? Map.of() : YamlText.read(current);
            secrets = decrypt(encrypted);
            text = current;
        }
    }

    private Map<String, String> decrypt(Map<String, Object> texts) {
        final var found = new LinkedHashMap<String, String>();
        texts.forEach((key, value) -> {
            try {
                found.put(key, new String(cipher.decrypt(Base64.getDecoder().decode(String.valueOf(value))), StandardCharsets.UTF_8));
            } catch (ApiException | IllegalArgumentException exception) {
                // Such as a file brought from another computer
                log.warn("The secrets of {} could not be decrypted and must be entered again.", key, exception);
            }
        });
        return found;
    }

    private String readText() {
        final var current = TextFiles.read(file);
        final var old = current == null ? TextFiles.read(oldFile) : null;
        if (old == null) {
            return current;
        }
        // It was JSON with only texts in it, which is also YAML
        final var brought = YamlText.update(null, YamlText.read(old));
        TextFiles.write(file, brought);
        TextFiles.delete(oldFile);
        return brought;
    }

}
