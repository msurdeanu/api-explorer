package org.apiexplorer.domain;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A directory with several APIs and their environments, which can be shared with others.
 *
 * @param problems what could not be read, such as a file with a mistake. The rest can still be used
 */
public record Workspace(Path directory, String name, List<Api> apis, List<String> problems) {

    public Optional<Api> find(String apiId) {
        return apis.stream().filter(api -> api.id().equals(apiId)).findFirst();
    }

    /**
     * The workspace with an API added, or in place of the previous one with the same id.
     */
    public Workspace with(Api changed) {
        final var others = apis.stream().filter(api -> !api.id().equals(changed.id()));
        return new Workspace(directory, name, sort(Stream.concat(others, Stream.of(changed))), problems);
    }

    public Workspace without(String apiId) {
        return new Workspace(directory, name, apis.stream().filter(api -> !api.id().equals(apiId)).toList(), problems);
    }

    public static List<Api> sort(Stream<Api> apis) {
        return apis.sorted((first, second) -> String.CASE_INSENSITIVE_ORDER.compare(first.label(), second.label())).toList();
    }

}
