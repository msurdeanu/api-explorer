package org.apiexplorer.storage;

import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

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
    /** The texts, not encrypted, by the environment. */
    private Map<String, String> secrets;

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

    public synchronized Map<String, String> readAll() {
        if (secrets == null) {
            secrets = load();
        }
        return secrets;
    }

    /**
     * Changes some of the secrets.
     *
     * @param changes the new texts. Null forgets one
     */
    public synchronized void write(Map<String, String> changes) {
        final var changed = new LinkedHashMap<>(readAll());
        changes.forEach((key, secret) -> {
            if (secret == null) {
                changed.remove(key);
            } else {
                changed.put(key, secret);
            }
        });
        if (changed.equals(secrets)) {
            return;
        }
        if (cipher.isAvailable()) {
            final var encrypted = new LinkedHashMap<String, Object>();
            changed.forEach((key, secret) -> encrypted.put(key, Base64.getEncoder().encodeToString(cipher.encrypt(secret.getBytes(StandardCharsets.UTF_8)))));
            TextFiles.write(file, YamlText.update(null, encrypted));
        }
        secrets = changed;
    }

    private Map<String, String> load() {
        final var found = new LinkedHashMap<String, String>();
        if (!cipher.isAvailable()) {
            return found;
        }
        try {
            readEncrypted().forEach((key, encrypted) -> {
                try {
                    found.put(key, new String(cipher.decrypt(Base64.getDecoder().decode(String.valueOf(encrypted))), StandardCharsets.UTF_8));
                } catch (ApiException | IllegalArgumentException exception) {
                    // Such as a file brought from another computer
                    log.warn("The secrets of {} could not be decrypted and must be entered again.", key, exception);
                }
            });
        } catch (ApiException exception) {
            log.warn("The secrets could not be read from {} and must be entered again.", file, exception);
        }
        return found;
    }

    private Map<String, Object> readEncrypted() {
        final var text = TextFiles.read(file);
        final var old = text == null ? TextFiles.read(oldFile) : null;
        if (old == null) {
            return text == null ? Map.of() : YamlText.read(text);
        }
        // It was JSON with only texts in it, which is also YAML
        final var values = YamlText.read(old);
        TextFiles.write(file, YamlText.update(null, values));
        TextFiles.delete(oldFile);
        return values;
    }

}
