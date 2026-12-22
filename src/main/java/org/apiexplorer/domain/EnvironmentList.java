package org.apiexplorer.domain;

import java.util.List;

/**
 * The environments of an API. There is always at least one.
 *
 * @param selectedId the one in use
 */
public record EnvironmentList(String selectedId, List<Environment> environments) {

    public Environment selected() {
        return environments.stream().filter(environment -> environment.id().equals(selectedId)).findFirst().orElse(environments.getFirst());
    }

}
