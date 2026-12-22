package org.apiexplorer.domain;

import java.util.List;
import java.util.Map;

/**
 * A place where an API runs, such as a test server.
 *
 * @param id         the name of its file, without the extension. It stays the same when the environment is renamed
 * @param variables  the values put in a request in place of {@code {{name}}}
 * @param secrets    the names of the variables whose values are not shared, see {@link EnvironmentSecrets}
 * @param production whether to ask before a request which may change data
 */
public record Environment(String id, String name, String server, Map<String, String> variables, List<String> secrets, boolean production) {

    public Environment {
        variables = variables == null ? Map.of() : variables;
        secrets = secrets == null ? List.of() : secrets;
    }

}
