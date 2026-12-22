package org.apiexplorer.domain;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * What a user entered for an environment, and which is never written in the workspace.
 *
 * @param origin      the server they were entered for, see {@link org.apiexplorer.http.Variables#origin}
 * @param variables   the values of the secret variables, by their names
 * @param credentials what was entered in Authorize, by the name of the security scheme
 * @param logins      how to obtain the OAuth 2 tokens, by the name of the security scheme
 */
public record EnvironmentSecrets(String origin, Map<String, String> variables, Map<String, String> credentials,
                                 Map<String, OAuthLogin> logins) {

    public static final EnvironmentSecrets NONE = new EnvironmentSecrets("", Map.of(), Map.of(), Map.of());

    public EnvironmentSecrets {
        origin = origin == null ? "" : origin;
        variables = withoutEmpty(variables);
        credentials = withoutEmpty(credentials);
        logins = logins == null ? Map.of() : Map.copyOf(logins);
    }

    public boolean hasNone() {
        return variables.isEmpty() && credentials.isEmpty() && logins.isEmpty();
    }

    private static Map<String, String> withoutEmpty(Map<String, String> values) {
        return values == null ? Map.of() : values.entrySet().stream().filter(entry -> !entry.getValue().isEmpty())
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    @Override
    public String toString() {
        // The values must not reach the log
        return "EnvironmentSecrets" + variables.keySet() + credentials.keySet() + logins.keySet();
    }

}
