package org.apiexplorer.view;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.EnvironmentList;
import org.apiexplorer.domain.EnvironmentSecrets;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.domain.SavedValues;
import org.apiexplorer.http.Variables;
import org.apiexplorer.openapi.ApiDocument;
import org.apiexplorer.openapi.Operation;
import org.apiexplorer.service.SecretService;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An API open in the window, with what counts for all its endpoints.
 *
 * @param directory the workspace of the API
 * @param endpoints the favorite and the recent ones
 * @param values    the saved values of the endpoints
 * @param responses the answers which are still in memory, of all the APIs
 */
record ApiSession(Path directory, String apiId, ApiDocument document, ObjectProperty<EnvironmentList> environments,
                  ObjectProperty<HandyEndpoints> endpoints, ObjectProperty<List<SavedValues>> values, SecretService secretService, KeptResponses responses) {

    ApiSession(Path directory, String apiId, ApiDocument document, EnvironmentList environments, HandyEndpoints endpoints, SecretService secretService,
               KeptResponses responses) {
        this(directory, apiId, document, new SimpleObjectProperty<>(environments), new SimpleObjectProperty<>(endpoints),
            new SimpleObjectProperty<>(List.of()), secretService, responses);
    }

    /**
     * The environment in use.
     */
    Environment environment() {
        return environments.get().selected();
    }

    List<Environment> others() {
        final var current = environment();
        return environments.get().environments().stream().filter(environment -> environment != current).toList();
    }

    void select(Environment environment) {
        environments.set(new EnvironmentList(environment.id(), environments.get().environments()));
    }

    boolean isFavorite(Operation operation) {
        return endpoints.get().isFavorite(operation.key());
    }

    void toggleFavorite(Operation operation) {
        final var current = endpoints.get();
        endpoints.set(isFavorite(operation) ? current.withoutFavorite(operation.key()) : current.withFavorite(operation.key()));
    }

    void addRecent(Operation operation) {
        endpoints.set(endpoints.get().withRecent(operation.key()));
    }

    EnvironmentSecrets secretsOf(Environment environment) {
        return secretService.find(directory, apiId, environment.id());
    }

    /**
     * The environment together with the values of its secrets, as it is needed to fill in a request.
     */
    Environment withSecrets(Environment environment) {
        return fill(environment, secretsOf(environment).variables());
    }

    /**
     * Whether the secrets were entered for another server. Somebody else may change the address in the files of the
     * workspace, and must not get them this way.
     */
    boolean isServerChanged(Environment environment) {
        final var secrets = secretsOf(environment);
        return !secrets.hasNone() && !secrets.origin().equals(Variables.origin(withSecrets(environment)));
    }

    /**
     * Lets the secrets be sent to the server which the environment has now.
     */
    void acceptServer(Environment environment) {
        final var secrets = secretsOf(environment);
        save(environment, new EnvironmentSecrets(Variables.origin(withSecrets(environment)), secrets.variables(), secrets.credentials(), secrets.logins()));
    }

    /**
     * Keeps what the user has entered in Authorize. When the server is another one than before, the user may not know it, so
     * it is not accepted here and the next request still asks.
     */
    void saveCredentials(Environment environment, Map<String, String> credentials, Map<String, OAuthLogin> logins) {
        final var saved = secretsOf(environment);
        final var origin = isServerChanged(environment) ? saved.origin() : Variables.origin(withSecrets(environment));
        save(environment, new EnvironmentSecrets(origin, saved.variables(), credentials, logins));
    }

    /**
     * Keeps the secrets after the user changed the environments.
     *
     * @param changed the environments as they are now
     * @param values  the values of the secret variables of each environment, by its id
     */
    void saveSecrets(EnvironmentList changed, Map<String, Map<String, String>> values) {
        final var before = environments.get().environments();
        final var secrets = new HashMap<String, EnvironmentSecrets>();
        // Those of a removed environment are forgotten
        before.forEach(environment -> secrets.put(environment.id(), EnvironmentSecrets.NONE));
        for (final var environment : changed.environments()) {
            final var entered = values.getOrDefault(environment.id(), Map.of());
            final var old = before.stream().filter(other -> other.id().equals(environment.id())).findFirst();
            final var saved = old.map(this::secretsOf).orElse(EnvironmentSecrets.NONE);
            final var origin = Variables.origin(fill(environment, entered));
            // Only what the user has just changed says that the server is the right one
            final var same = old.isPresent() && saved.variables().equals(new EnvironmentSecrets("", entered, null, null).variables())
                && origin.equals(Variables.origin(withSecrets(old.get())));
            secrets.put(environment.id(), new EnvironmentSecrets(same ? saved.origin() : origin, entered, saved.credentials(), saved.logins()));
        }
        secretService.save(directory, apiId, secrets);
    }

    private void save(Environment environment, EnvironmentSecrets secrets) {
        secretService.save(directory, apiId, Map.of(environment.id(), secrets));
    }

    private static Environment fill(Environment environment, Map<String, String> values) {
        final var variables = new HashMap<>(environment.variables());
        // Only those which the environment still has
        environment.secrets().stream().filter(values::containsKey).forEach(name -> variables.put(name, values.get(name)));
        return new Environment(environment.id(), environment.name(), environment.server(), variables, environment.secrets(), environment.production());
    }

}
