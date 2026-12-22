package org.apiexplorer.storage;

import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.Workspace;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The files of a workspace:
 * <pre>
 * workspace.yaml
 * apis/orders/api.yaml
 * apis/orders/openapi.yaml
 * apis/orders/environments/test.yaml
 * </pre>
 * They may also be changed by somebody else, for instance by {@code git pull}. A file which is no longer as it was read is
 * never replaced.
 */
public class WorkspaceFiles {

    static final String WORKSPACE_FILE = "workspace.yaml";
    static final String APIS = "apis";
    static final String API_FILE = "api.yaml";
    static final String ENVIRONMENTS = "environments";
    static final String EXTENSION = ".yaml";
    /** Grows only when an older version of the application would misunderstand the files. */
    private static final int VERSION = 1;

    /** The files with the text they had when they were read or written here. */
    private final Map<Path, String> known = new HashMap<>();

    public static boolean isWorkspace(Path directory) {
        return Files.isRegularFile(directory.resolve(WORKSPACE_FILE));
    }

    /**
     * Makes a workspace in a directory, which may already have other files, such as those of a Git repository.
     */
    public synchronized void create(Path directory, String name) {
        final var file = directory.resolve(WORKSPACE_FILE);
        if (Files.exists(file)) {
            throw new ApiException("There is already a workspace in " + directory);
        }
        final var values = new LinkedHashMap<String, Object>();
        values.put("version", VERSION);
        values.put("name", name);
        TextFiles.write(file, YamlText.update(null, values));
    }

    public synchronized Workspace read(Path directory) {
        final var texts = readTexts(directory);
        final var main = texts.get(directory.resolve(WORKSPACE_FILE));
        if (main == null) {
            throw new ApiException("There is no " + WORKSPACE_FILE + " in " + directory + ", so it is not a workspace.");
        }
        final var name = readName(directory, main);
        known.keySet().removeIf(file -> file.startsWith(directory));
        known.putAll(texts);
        final var problems = new ArrayList<String>();
        final var apis = new ArrayList<Api>();
        for (final var folder : list(directory.resolve(APIS), Files::isDirectory)) {
            final var text = texts.get(folder.resolve(API_FILE));
            if (text != null) {
                try {
                    apis.add(readApi(directory, folder, text, texts, problems));
                } catch (ApiException exception) {
                    problems.add(relativeName(directory, folder.resolve(API_FILE)) + ": " + exception.getMessage());
                }
            }
        }
        return new Workspace(directory, name, Workspace.sort(apis.stream()), List.copyOf(problems));
    }

    /**
     * Whether somebody else changed the files since they were read.
     */
    public synchronized boolean isChanged(Path directory) {
        final var before = new HashMap<>(known);
        before.keySet().removeIf(file -> !file.startsWith(directory));
        return !before.equals(readTexts(directory));
    }

    /**
     * Saves what is different from the previous state, and leaves the other files as they are, with the comments somebody
     * may have written in them.
     *
     * @param previous the API as it was read, or null for a new one
     */
    public synchronized void write(Path directory, Api previous, Api api) {
        final var folder = folder(directory, api.id());
        final var changed = new LinkedHashMap<Path, String>();
        if (previous == null || !describe(previous).equals(describe(api))) {
            final var file = folder.resolve(API_FILE);
            changed.put(file, YamlText.update(known.get(file), describe(api)));
        }
        final var before = previous == null ? List.<Environment>of() : previous.environments();
        api.environments().stream().filter(environment -> !before.contains(environment)).forEach(environment -> {
            final var target = environmentFile(folder, environment.id());
            changed.put(target, YamlText.update(known.get(target), describe(environment)));
        });
        final var ids = api.environments().stream().map(Environment::id).toList();
        before.stream().map(Environment::id).filter(id -> !ids.contains(id)).forEach(id -> changed.put(environmentFile(folder, id), null));
        // All of them are checked before the first one is written
        changed.keySet().forEach(target -> check(directory, target));
        changed.forEach(this::save);
    }

    /**
     * Deletes the files of an API. What the application does not know in its directory stays there.
     */
    public synchronized void delete(Path directory, Api api) {
        final var folder = folder(directory, api.id());
        final var files = known.keySet().stream().filter(file -> file.startsWith(folder)).toList();
        files.forEach(file -> check(directory, file));
        files.forEach(file -> save(file, null));
        documentNames(api).forEach(name -> TextFiles.delete(folder.resolve(name)));
        removeIfEmpty(folder.resolve(ENVIRONMENTS));
        removeIfEmpty(folder);
    }

    /**
     * The names which are in use in the directory of the APIs, also by what is not an API.
     */
    public List<String> findFolders(Path directory) {
        return list(directory.resolve(APIS), _ -> true).stream().map(WorkspaceFiles::name).toList();
    }

    /**
     * The names which are in use for the environments of an API, also by files with a mistake.
     */
    public List<String> findEnvironmentIds(Path directory, String apiId) {
        return list(folder(directory, apiId).resolve(ENVIRONMENTS), _ -> true).stream().map(file -> name(file).replaceFirst("\\.ya?ml$", "")).toList();
    }

    /**
     * The document kept in the directory of an API, or null when it is not there.
     *
     * @param name from the file of the API, so it may have been written by anybody
     */
    public String readDocument(Path directory, String apiId, String name) {
        return TextFiles.read(folder(directory, apiId).resolve(checkName(name)));
    }

    public void writeDocument(Path directory, String apiId, String name, String text) {
        if (!text.equals(readDocument(directory, apiId, name))) {
            TextFiles.write(folder(directory, apiId).resolve(checkName(name)), text);
        }
    }

    public void deleteDocument(Path directory, String apiId, String name) {
        TextFiles.delete(folder(directory, apiId).resolve(checkName(name)));
    }

    /**
     * The files which belong to a workspace, for an archive. Others in its directory may be private.
     */
    List<Path> findFiles(Workspace workspace) {
        final var directory = workspace.directory();
        final var documents = workspace.apis().stream()
            .flatMap(api -> documentNames(api).stream().map(name -> folder(directory, api.id()).resolve(name))).filter(Files::isRegularFile);
        return Stream.concat(readTexts(directory).keySet().stream(), documents).toList();
    }

    private static List<String> documentNames(Api api) {
        return Stream.of(api.isRemote() ? "" : api.source(), api.copy()).filter(name -> !name.isEmpty()).distinct().toList();
    }

    private static String readName(Path directory, String text) {
        try {
            final var properties = YamlText.read(text);
            final var version = YamlText.text(properties, "version");
            if (version.matches("\\d{1,9}") && Integer.parseInt(version) > VERSION) {
                throw new ApiException("it was made by a newer version of the application");
            }
            final var name = YamlText.text(properties, "name");
            return name.isEmpty() ? name(directory) : name;
        } catch (ApiException exception) {
            throw new ApiException("The workspace could not be opened. " + directory.resolve(WORKSPACE_FILE) + ": " + exception.getMessage(), exception);
        }
    }

    private static Api readApi(Path directory, Path folder, String text, Map<Path, String> texts, List<String> problems) {
        final var properties = YamlText.read(text);
        final var source = YamlText.text(properties, "source");
        if (source.isEmpty()) {
            throw new ApiException("source is missing, the address of the document");
        }
        final var copy = YamlText.text(properties, "copy");
        if (!Api.isRemote(source)) {
            checkName(source);
        }
        if (!copy.isEmpty()) {
            checkName(copy);
        }
        final var environments = new TreeMap<String, Environment>();
        texts.forEach((file, content) -> {
            if (file.getParent().equals(folder.resolve(ENVIRONMENTS))) {
                final var id = name(file).replaceFirst("\\.yaml$", "");
                try {
                    environments.put(id, readEnvironment(id, content));
                } catch (ApiException exception) {
                    problems.add(relativeName(directory, file) + ": " + exception.getMessage());
                }
            }
        });
        list(folder.resolve(ENVIRONMENTS), file -> name(file).endsWith(".yml"))
            .forEach(file -> problems.add(relativeName(directory, file) + ": the name of the file must end with " + EXTENSION));
        // First those with a place in the list, then the others by their names
        final var ordered = new ArrayList<Environment>();
        YamlText.texts(properties, ENVIRONMENTS).stream().map(environments::remove).filter(Objects::nonNull).forEach(ordered::add);
        ordered.addAll(environments.values());
        return new Api(name(folder), YamlText.text(properties, "name"), source, copy, List.copyOf(ordered));
    }

    private static Environment readEnvironment(String id, String text) {
        final var properties = YamlText.read(text);
        final var server = YamlText.text(properties, "server");
        if (server.isEmpty()) {
            throw new ApiException("server is missing, the address of the server");
        }
        final var name = YamlText.text(properties, "name");
        final var secrets = YamlText.texts(properties, "secrets");
        final var variables = YamlText.textMap(properties, "variables");
        secrets.forEach(variables::remove);
        return new Environment(id, name.isEmpty() ? id : name, server, variables, secrets, "true".equalsIgnoreCase(YamlText.text(properties, "production")));
    }

    private static Map<String, Object> describe(Api api) {
        final var ids = api.environments().stream().map(Environment::id).toList();
        final var values = new LinkedHashMap<String, Object>();
        values.put("name", api.name().isEmpty() ? null : api.name());
        values.put("source", api.source());
        values.put("copy", api.copy().isEmpty() ? null : api.copy());
        // The files are already in the order of their names
        values.put(ENVIRONMENTS, ids.stream().sorted().toList().equals(ids) ? null : ids);
        return values;
    }

    private static Map<String, Object> describe(Environment environment) {
        final var values = new LinkedHashMap<String, Object>();
        values.put("name", environment.name());
        values.put("server", environment.server());
        values.put("production", environment.production());
        values.put("variables", environment.variables().isEmpty() ? null : environment.variables());
        values.put("secrets", environment.secrets().isEmpty() ? null : environment.secrets());
        return values;
    }

    /**
     * The small files of a workspace, without the documents.
     */
    private static Map<Path, String> readTexts(Path directory) {
        final var files = new ArrayList<Path>();
        files.add(directory.resolve(WORKSPACE_FILE));
        for (final var folder : list(directory.resolve(APIS), Files::isDirectory)) {
            files.add(folder.resolve(API_FILE));
            files.addAll(list(folder.resolve(ENVIRONMENTS), file -> name(file).endsWith(EXTENSION)));
        }
        final var texts = new LinkedHashMap<Path, String>();
        files.forEach(file -> {
            final var text = TextFiles.read(file);
            if (text != null) {
                texts.put(file, text);
            }
        });
        return texts;
    }

    private void check(Path directory, Path file) {
        if (!Objects.equals(known.get(file), TextFiles.read(file))) {
            throw new ApiException(relativeName(directory, file) + " was changed outside the application, so nothing was saved. "
                + "Reload the workspace, then make the change again.");
        }
    }

    /**
     * Writes a file, or deletes it when it has no text.
     */
    private void save(Path file, String text) {
        if (text == null) {
            TextFiles.delete(file);
            known.remove(file);
        } else {
            TextFiles.write(file, text);
            known.put(file, text);
        }
    }

    private static void removeIfEmpty(Path folder) {
        if (Files.isDirectory(folder) && list(folder, _ -> true).isEmpty()) {
            TextFiles.delete(folder);
        }
    }

    private static List<Path> list(Path folder, Predicate<Path> filter) {
        final var files = folder.toFile().listFiles();
        return files == null ? List.of() : Arrays.stream(files).map(file -> folder.resolve(file.getName())).filter(filter).sorted().toList();
    }

    private static Path folder(Path directory, String apiId) {
        return directory.resolve(APIS).resolve(checkName(apiId));
    }

    private static Path environmentFile(Path folder, String id) {
        return folder.resolve(ENVIRONMENTS).resolve(checkName(id) + EXTENSION);
    }

    /**
     * Refuses a path. A workspace received from somebody must not read other files, nor reach another computer.
     */
    private static String checkName(String name) {
        if (name.isBlank() || name.matches(".*[/\\\\:*?\"<>|\\p{Cntrl}].*") || name.startsWith(".")) {
            throw new ApiException("not an address which starts with http, nor the name of a file next to " + API_FILE + ": " + name);
        }
        return name;
    }

    private static String name(Path file) {
        return String.valueOf(file.getFileName());
    }

    private static String relativeName(Path directory, Path file) {
        return directory.relativize(file).toString().replace('\\', '/');
    }

}
