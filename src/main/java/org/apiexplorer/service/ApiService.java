package org.apiexplorer.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.FileNames;
import org.apiexplorer.domain.SavedValues;
import org.apiexplorer.domain.Workspace;
import org.apiexplorer.openapi.ApiDocument;
import org.apiexplorer.openapi.DocumentLoader;
import org.apiexplorer.openapi.LoadedDocument;
import org.apiexplorer.storage.WorkspaceFiles;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Stream;

/**
 * The APIs of a workspace, and their documents. What changes a workspace returns it as it is after the change.
 */
@Slf4j
@RequiredArgsConstructor
public class ApiService {

    private final DocumentLoader documentLoader;
    private final WorkspaceFiles files;
    private final SecretService secretService;

    /**
     * Reads the document of an API. When its server does not answer, the copy in the workspace is used.
     */
    public Opened open(Path directory, Api api) throws InterruptedException {
        if (!api.isRemote()) {
            final var text = files.readDocument(directory, api.id(), api.source());
            if (text == null) {
                throw new ApiException("The document " + api.source() + " is missing from the directory of the API " + api.label() + ".");
            }
            return new Opened(documentLoader.parse(api.source(), text, null).document(), "");
        }
        try {
            return new Opened(documentLoader.load(api.source()).document(), "");
        } catch (ApiException failure) {
            final var text = api.copy().isEmpty() ? null : files.readDocument(directory, api.id(), api.copy());
            if (text == null) {
                throw failure;
            }
            log.info("The copy of {} is used.", api.source(), failure);
            return new Opened(documentLoader.parse(api.source(), text, URI.create(api.source())).document(),
                "The copy from the workspace is shown. " + failure.getMessage());
        }
    }

    /**
     * Adds an API, with an environment for each server of its document. A document from a file is copied in the workspace,
     * because the others do not have the file.
     */
    public Added add(Workspace workspace, String name, LoadedDocument loaded) {
        final var document = loaded.document();
        final var directory = workspace.directory();
        final var label = name.isBlank() ? titleOf(document) : name.strip();
        final var id = FileNames.create(label, "api", files.findFolders(directory));
        final var remote = Api.isRemote(document.source());
        final var source = remote ? document.source() : loaded.fileName();
        final var api = new Api(id, label, source, "", createEnvironments(document, List.of()));
        if (!remote) {
            files.writeDocument(directory, id, source, loaded.text());
        }
        return new Added(save(workspace, api), api);
    }

    /**
     * Saves an API of the workspace, or a new one.
     */
    public Workspace save(Workspace workspace, Api api) {
        files.write(workspace.directory(), workspace.find(api.id()).orElse(null), api);
        return workspace.with(api);
    }

    /**
     * Fills in what the files of an API do not say, from its document.
     */
    public Api complete(Workspace workspace, Api api, ApiDocument document) {
        final var named = api.name().isBlank() ? api.withName(titleOf(document)) : api;
        return named.environments().isEmpty()
            ? named.withEnvironments(createEnvironments(document, findEnvironmentIds(workspace, api))) : named;
    }

    public Workspace delete(Workspace workspace, Api api) {
        files.delete(workspace.directory(), api);
        secretService.forget(workspace.directory(), api.id());
        return workspace.without(api.id());
    }

    /**
     * Reads a document which is not in the workspace yet, or a newer version of it.
     */
    public LoadedDocument load(String source) throws InterruptedException {
        return documentLoader.load(source);
    }

    /**
     * Keeps a copy of the document in the workspace, in place of the previous one.
     */
    public Workspace saveCopy(Workspace workspace, Api api, LoadedDocument loaded) {
        return saveDocument(workspace, api.withDocument(api.source(), loaded.fileName()), loaded, api.copy());
    }

    public Workspace deleteCopy(Workspace workspace, Api api) {
        final var saved = save(workspace, api.withDocument(api.source(), ""));
        files.deleteDocument(workspace.directory(), api.id(), api.copy());
        return saved;
    }

    /**
     * Puts another file in place of the document which is in the workspace.
     */
    public Workspace replaceDocument(Workspace workspace, Api api, LoadedDocument loaded) {
        return saveDocument(workspace, api.withDocument(loaded.fileName(), ""), loaded, api.source());
    }

    /**
     * The ids a new environment cannot have.
     */
    public List<String> findEnvironmentIds(Workspace workspace, Api api) {
        return files.findEnvironmentIds(workspace.directory(), api.id());
    }

    /**
     * Saves values for an endpoint, in place of the previous ones with the same id.
     */
    public Workspace saveValues(Workspace workspace, Api api, SavedValues values) {
        final var saved = values.id().isEmpty()
            ? values.withId(FileNames.create(values.name() + " " + values.endpoint(), "values", files.findValueIds(workspace.directory(), api.id()))) : values;
        return save(workspace, api.withValues(Stream.concat(withoutValues(api, saved.id()), Stream.of(saved)).toList()));
    }

    public Workspace deleteValues(Workspace workspace, Api api, String id) {
        return save(workspace, api.withValues(withoutValues(api, id).toList()));
    }

    private static Stream<SavedValues> withoutValues(Api api, String id) {
        return api.values().stream().filter(values -> !values.id().equals(id));
    }

    private Workspace saveDocument(Workspace workspace, Api api, LoadedDocument loaded, String previousName) {
        final var saved = save(workspace, api);
        files.writeDocument(workspace.directory(), api.id(), loaded.fileName(), loaded.text());
        if (!previousName.isEmpty() && !previousName.equals(loaded.fileName())) {
            files.deleteDocument(workspace.directory(), api.id(), previousName);
        }
        return saved;
    }

    private static String titleOf(ApiDocument document) {
        // A document without a title has its address there
        return document.title().equals(document.source()) ? Api.describe(document.source()).replaceFirst("^.*[/\\\\]", "") : document.title();
    }

    private static List<Environment> createEnvironments(ApiDocument document, Collection<String> takenIds) {
        final var names = new LinkedHashSet<String>();
        final var ids = new ArrayList<>(takenIds);
        final var environments = new ArrayList<Environment>();
        for (final var server : new LinkedHashSet<>(document.servers())) {
            final var host = Api.describe(server);
            final var name = "localhost".equals(host) || "127.0.0.1".equals(host) ? "Local" : host;
            final var unique = names.add(name) ? name : server;
            final var id = FileNames.create(unique, "environment", ids);
            ids.add(id);
            environments.add(new Environment(id, unique, server, null, null, false));
        }
        return List.copyOf(environments);
    }

    /**
     * A document which was read.
     *
     * @param notice what the user should know about it, or an empty text
     */
    public record Opened(ApiDocument document, String notice) {
    }

    /**
     * The workspace with a new API.
     */
    public record Added(Workspace workspace, Api api) {
    }

}
