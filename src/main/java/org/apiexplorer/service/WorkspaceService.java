package org.apiexplorer.service;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.FileNames;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.domain.Workspace;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.WorkspaceArchive;
import org.apiexplorer.storage.WorkspaceFiles;
import org.apiexplorer.storage.WorkspaceListFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The workspaces of this user, and what is in use in each of them.
 */
@RequiredArgsConstructor
public class WorkspaceService {

    private final WorkspaceFiles files;
    private final WorkspaceListFile listFile;
    private final WorkspaceArchive archive;
    private final FirstWorkspace firstWorkspace;
    private final SecretService secretService;
    private final DataDirectory dataDirectory;

    /**
     * The workspaces opened before, by their names.
     */
    public List<Known> findAll() {
        return readList().workspaces().entrySet().stream().map(entry -> new Known(Path.of(entry.getKey()), entry.getValue().name()))
            .sorted((first, second) -> String.CASE_INSENSITIVE_ORDER.compare(first.name(), second.name())).toList();
    }

    /**
     * Opens the workspace used last. At the first start it is a new one, with what was in use before there were workspaces.
     */
    public synchronized Workspace openLast() {
        final var saved = listFile.read();
        final var current = saved.map(WorkspaceListFile.Content::current).orElse(null);
        if (current != null) {
            return open(Path.of(current));
        }
        final var directory = dataDirectory.resolve("workspaces").resolve("personal");
        if (WorkspaceFiles.isWorkspace(directory)) {
            return open(directory);
        }
        if (saved.isPresent()) {
            return create(directory, FirstWorkspace.NAME);
        }
        final var first = firstWorkspace.create(directory);
        update(directory, first.entry());
        final var workspace = open(directory);
        final var problems = Stream.concat(first.problems().stream(), workspace.problems().stream()).toList();
        return new Workspace(directory, workspace.name(), workspace.apis(), problems);
    }

    public synchronized Workspace open(Path directory) {
        final var path = directory.toAbsolutePath().normalize();
        final var workspace = files.read(path);
        update(path, findEntry(path).withName(workspace.name()));
        return workspace;
    }

    /**
     * Makes a workspace in a directory, which may be the one of a Git repository.
     */
    public synchronized Workspace create(Path directory, String name) {
        files.create(directory.toAbsolutePath().normalize(), name);
        return open(directory);
    }

    /**
     * Takes a workspace out of the list. Its files stay where they are, but the secrets entered for it are lost.
     */
    public synchronized void forget(Path directory) {
        final var content = readList();
        content.workspaces().remove(directory.toString());
        listFile.write(new WorkspaceListFile.Content(directory.toString().equals(content.current()) ? null : content.current(), content.workspaces()));
        secretService.forget(directory);
    }

    public boolean isChanged(Workspace workspace) {
        return files.isChanged(workspace.directory());
    }

    public void exportArchive(Workspace workspace, Path target) {
        archive.write(workspace, target);
    }

    /**
     * Opens a workspace received as an archive.
     *
     * @param parent where to make its directory
     */
    public Workspace importArchive(Path source, Path parent) {
        final var taken = Optional.ofNullable(parent.toFile().list()).map(List::of).orElse(List.of());
        final var name = String.valueOf(source.getFileName()).replaceFirst("(?i)\\.zip$", "");
        final var directory = parent.resolve(FileNames.create(name, "workspace", taken)).toAbsolutePath().normalize();
        archive.extract(source, directory);
        return open(directory);
    }

    /**
     * Where a new workspace is proposed to be.
     */
    public Path proposeDirectory(String name) {
        final var parent = Path.of(System.getProperty("user.home"), "api-workspaces");
        final var taken = Optional.ofNullable(parent.toFile().list()).map(List::of).orElse(List.of());
        return parent.resolve(FileNames.create(name, "workspace", taken));
    }

    /**
     * Checks a directory before a workspace is made in it.
     */
    public void checkNew(Path directory) {
        if (!directory.isAbsolute()) {
            throw new ApiException("Enter the whole path of the folder.");
        }
        if (WorkspaceFiles.isWorkspace(directory)) {
            throw new ApiException("There is already a workspace in this folder. Use Open a folder.");
        }
        if (Files.exists(directory) && !Files.isDirectory(directory)) {
            throw new ApiException("This is a file, not a folder.");
        }
    }

    /**
     * The API used last in a workspace.
     */
    public Optional<String> findApi(Path directory) {
        return Optional.ofNullable(findEntry(directory).api());
    }

    public synchronized void selectApi(Path directory, String apiId) {
        update(directory, findEntry(directory).withApi(apiId));
    }

    /**
     * The id of the environment used last for an API, or an empty text.
     */
    public String findEnvironment(Path directory, String apiId) {
        return findEntry(directory).environments().getOrDefault(apiId, "");
    }

    public synchronized void selectEnvironment(Path directory, String apiId, String environmentId) {
        update(directory, findEntry(directory).withEnvironment(apiId, environmentId));
    }

    /**
     * The favorite and the recent endpoints of an API.
     */
    public HandyEndpoints findEndpoints(Path directory, String apiId) {
        return findEntry(directory).endpoints().getOrDefault(apiId, HandyEndpoints.NONE);
    }

    public synchronized void saveEndpoints(Path directory, String apiId, HandyEndpoints endpoints) {
        update(directory, findEntry(directory).withEndpoints(apiId, endpoints));
    }

    private WorkspaceListFile.Entry findEntry(Path directory) {
        return readList().workspaces().getOrDefault(directory.toString(), WorkspaceListFile.Entry.NONE);
    }

    /**
     * Saves what is in use in a workspace, which becomes the last one used.
     */
    private void update(Path directory, WorkspaceListFile.Entry entry) {
        final var content = readList();
        content.workspaces().put(directory.toString(), entry);
        final var changed = new WorkspaceListFile.Content(directory.toString(), content.workspaces());
        if (!listFile.read().equals(Optional.of(changed))) {
            listFile.write(changed);
        }
    }

    private WorkspaceListFile.Content readList() {
        return listFile.read().orElseGet(() -> new WorkspaceListFile.Content(null, null));
    }

    /**
     * A workspace opened before.
     */
    public record Known(Path directory, String name) {
    }

}
