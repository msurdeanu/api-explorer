package org.apiexplorer.service;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.EnvironmentSecrets;
import org.apiexplorer.storage.SecretsFile;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * The secrets of the environments. They belong to this user, and never reach the files of a workspace.
 */
@RequiredArgsConstructor
public class SecretService {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    /** Cannot be in the name of a file. */
    private static final String SEPARATOR = "|";

    private final SecretsFile secretsFile;

    /**
     * Whether the secrets are still there after the application is closed.
     */
    public boolean isPersistent() {
        return secretsFile.isPersistent();
    }

    public EnvironmentSecrets find(Path directory, String apiId, String environmentId) {
        final var text = secretsFile.read(prefix(directory, apiId) + environmentId);
        return text == null ? EnvironmentSecrets.NONE : MAPPER.readValue(text, EnvironmentSecrets.class);
    }

    /**
     * Keeps the secrets of some environments of an API, by their ids.
     */
    public void save(Path directory, String apiId, Map<String, EnvironmentSecrets> secrets) {
        final var changes = new HashMap<String, String>();
        secrets.forEach((id, secret) -> changes.put(prefix(directory, apiId) + id, secret.hasNone() ? null : MAPPER.writeValueAsString(secret)));
        secretsFile.write(changes);
    }

    /**
     * Forgets the secrets of an API.
     */
    public void forget(Path directory, String apiId) {
        forget(prefix(directory, apiId));
    }

    /**
     * Forgets the secrets of a whole workspace.
     */
    public void forget(Path directory) {
        forget(directory + SEPARATOR);
    }

    private void forget(String prefix) {
        final var changes = new HashMap<String, String>();
        secretsFile.readAll().keySet().stream().filter(key -> key.startsWith(prefix)).forEach(key -> changes.put(key, null));
        secretsFile.write(changes);
    }

    private static String prefix(Path directory, String apiId) {
        return directory + SEPARATOR + apiId + SEPARATOR;
    }

}
