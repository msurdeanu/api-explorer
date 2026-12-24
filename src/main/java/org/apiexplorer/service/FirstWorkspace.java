package org.apiexplorer.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.EnvironmentList;
import org.apiexplorer.domain.FileNames;
import org.apiexplorer.openapi.DocumentLoader;
import org.apiexplorer.openapi.LoadedDocument;
import org.apiexplorer.storage.EnvironmentFile;
import org.apiexplorer.storage.OldSettingsFile;
import org.apiexplorer.storage.WorkspaceFiles;
import org.apiexplorer.storage.WorkspaceListFile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Makes the first workspace of a user, with the documents and the environments from before there were workspaces. The old
 * files stay as they are.
 */
@Slf4j
@RequiredArgsConstructor
public class FirstWorkspace {

    static final String NAME = "Personal";

    private final WorkspaceFiles files;
    private final EnvironmentFile environmentFile;
    private final OldSettingsFile oldSettingsFile;
    private final DocumentLoader documentLoader;

    Result create(Path directory) {
        files.create(directory, NAME);
        final var problems = new ArrayList<String>();
        final var environments = readEnvironments(problems);
        final var ids = new ArrayList<String>();
        final var chosen = new LinkedHashMap<String, String>();
        final var sources = oldSettingsFile.read("documents", "recent").orElse("").lines().filter(line -> !line.isBlank()).toList();
        for (final var source : sources) {
            try {
                final var id = FileNames.create(Api.describe(source).replaceFirst("^.*[/\\\\]", ""), "api", ids);
                final var old = environments.get(source);
                final var copied = old == null || old.environments() == null || old.environments().isEmpty() ? List.<Environment>of() : copy(old, id, chosen);
                final var api = createApi(directory, id, source, copied);
                files.write(directory, null, api);
                ids.add(id);
            } catch (ApiException exception) {
                log.warn("{} was not added to the first workspace.", source, exception);
                problems.add(source + " was not added: " + exception.getMessage());
            }
        }
        return new Result(new WorkspaceListFile.Entry(NAME, ids.isEmpty() ? null : ids.getFirst(), chosen, Map.of()), List.copyOf(problems));
    }

    private Map<String, EnvironmentList> readEnvironments(List<String> problems) {
        try {
            return environmentFile.readAll();
        } catch (ApiException exception) {
            log.warn("The first workspace has no environments.", exception);
            problems.add(exception.getMessage());
            return Map.of();
        }
    }

    private Api createApi(Path directory, String id, String source, List<Environment> environments) {
        if (Api.isRemote(source)) {
            // Its name is the title of the document, which is read only when the API is opened
            return new Api(id, "", source, "", environments);
        }
        final var file = readFile(source);
        files.writeDocument(directory, id, file.document().fileName(), file.document().text());
        return new Api(id, file.title(), file.document().fileName(), "", environments);
    }

    private LoadedFile readFile(String source) {
        try {
            final var loaded = documentLoader.load(source);
            final var title = loaded.document().title();
            return new LoadedFile(title.equals(source) ? source.replaceFirst("^.*[/\\\\]", "") : title, loaded);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException("The reading was interrupted.", exception);
        }
    }

    private static List<Environment> copy(EnvironmentList old, String apiId, Map<String, String> chosen) {
        final var ids = new ArrayList<String>();
        final var environments = new ArrayList<Environment>();
        for (final var environment : old.environments()) {
            final var id = FileNames.create(environment.name(), "environment", ids);
            ids.add(id);
            environments.add(new Environment(id, environment.name(), environment.server(), environment.variables(), List.of(), environment.production()));
            if (environment == old.selected()) {
                chosen.put(apiId, id);
            }
        }
        return List.copyOf(environments);
    }

    /**
     * What was made.
     *
     * @param entry    what was in use
     * @param problems what could not be brought
     */
    record Result(WorkspaceListFile.Entry entry, List<String> problems) {
    }

    private record LoadedFile(String title, LoadedDocument document) {
    }

}
