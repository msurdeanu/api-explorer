package org.apiexplorer.storage;

import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.RequestValues;
import org.apiexplorer.domain.SavedValues;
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
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The files of a workspace:
 * <pre>
 * workspace.yaml
 * apis/orders/api.yaml
 * apis/orders/openapi.yaml
 * apis/orders/environments/test.yaml
 * apis/orders/values/test-client-get-orders.yaml
 * </pre>
 * They may also be changed by somebody else, for instance by {@code git pull}. A file which is no longer as it was read is
 * never replaced.
 */
public class WorkspaceFiles {

    static final String WORKSPACE_FILE = "workspace.yaml";
    static final String APIS = "apis";
    static final String API_FILE = "api.yaml";
    static final String ENVIRONMENTS = "environments";
    static final String VALUES = "values";
    static final String EXTENSION = ".yaml";
    /** Longer files could not be read again. */
    private static final int MAX_LENGTH = 2_000_000;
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
        final var unreadable = new LinkedHashMap<Path, String>();
        final var texts = readTexts(directory, unreadable);
        final var mistake = unreadable.remove(directory.resolve(WORKSPACE_FILE));
        if (mistake != null) {
            throw new ApiException("The workspace could not be opened. " + mistake);
        }
        final var main = texts.get(directory.resolve(WORKSPACE_FILE));
        if (main == null) {
            throw new ApiException("There is no " + WORKSPACE_FILE + " in " + directory + ", so it is not a workspace.");
        }
        final var name = readName(directory, main);
        known.keySet().removeIf(file -> file.startsWith(directory));
        known.putAll(texts);
        final var problems = new ArrayList<String>();
        unreadable.forEach((file, reason) -> problems.add(relativeName(directory, file) + ": " + reason));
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
        return !before.equals(readTexts(directory, new HashMap<>()));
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
        final var before = previous == null ? Map.<Path, Map<String, Object>>of() : describeParts(folder, previous);
        final var after = describeParts(folder, api);
        after.forEach((file, values) -> {
            if (!values.equals(before.get(file))) {
                changed.put(file, YamlText.update(known.get(file), values));
            }
        });
        before.keySet().stream().filter(file -> !after.containsKey(file)).forEach(file -> changed.put(file, null));
        if (changed.values().stream().anyMatch(text -> text != null && text.length() > MAX_LENGTH)) {
            throw new ApiException("There is too much text in it to be saved in the workspace, more than " + MAX_LENGTH / 1_000_000 + " MB.");
        }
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
        removeIfEmpty(folder.resolve(VALUES));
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
        return findIds(folder(directory, apiId).resolve(ENVIRONMENTS));
    }

    /**
     * The names which are in use for the saved values of an API, also by files with a mistake.
     */
    public List<String> findValueIds(Path directory, String apiId) {
        return findIds(folder(directory, apiId).resolve(VALUES));
    }

    private static List<String> findIds(Path folder) {
        return list(folder, _ -> true).stream().map(file -> name(file).replaceFirst("\\.ya?ml$", "")).toList();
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
        return Stream.concat(findTexts(directory).stream().filter(Files::isRegularFile), documents).toList();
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
        final var environments = readParts(directory, folder.resolve(ENVIRONMENTS), texts, WorkspaceFiles::readEnvironment, problems);
        final var values = readParts(directory, folder.resolve(VALUES), texts, WorkspaceFiles::readValues, problems);
        // First those with a place in the list, then the others by their names
        final var ordered = new ArrayList<Environment>();
        YamlText.texts(properties, ENVIRONMENTS).stream().map(environments::remove).filter(Objects::nonNull).forEach(ordered::add);
        ordered.addAll(environments.values());
        return new Api(name(folder), YamlText.text(properties, "name"), source, copy, List.copyOf(ordered)).withValues(values.values());
    }

    /**
     * Reads the files of a folder of an API, by their ids. One with a mistake is only added to the problems.
     */
    private static <T> Map<String, T> readParts(Path directory, Path folder, Map<Path, String> texts, BiFunction<String, String, T> reader,
                                                List<String> problems) {
        final var parts = new TreeMap<String, T>();
        texts.forEach((file, text) -> {
            if (file.getParent().equals(folder)) {
                final var id = name(file).replaceFirst("\\.yaml$", "");
                try {
                    parts.put(id, reader.apply(id, text));
                } catch (ApiException exception) {
                    problems.add(relativeName(directory, file) + ": " + exception.getMessage());
                }
            }
        });
        list(folder, file -> name(file).endsWith(".yml"))
            .forEach(file -> problems.add(relativeName(directory, file) + ": the name of the file must end with " + EXTENSION));
        return parts;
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

    private static SavedValues readValues(String id, String text) {
        final var properties = YamlText.read(text);
        final var endpoint = YamlText.text(properties, "endpoint");
        if (endpoint.isEmpty()) {
            throw new ApiException("endpoint is missing, such as GET /orders");
        }
        final var name = YamlText.text(properties, "name");
        final var headers = YamlText.rawText(properties, "headers");
        return new SavedValues(id, name.isEmpty() ? id : name, endpoint,
            new RequestValues(YamlText.textMaps(properties, "parameters"), headers == null ? "" : headers, YamlText.rawText(properties, "body")));
    }

    /**
     * What is in the files of an API, except for its main one.
     */
    private static Map<Path, Map<String, Object>> describeParts(Path folder, Api api) {
        final var parts = new LinkedHashMap<Path, Map<String, Object>>();
        api.environments().forEach(environment -> parts.put(partFile(folder, ENVIRONMENTS, environment.id()), describe(environment)));
        api.values().forEach(values -> parts.put(partFile(folder, VALUES, values.id()), describe(values)));
        return parts;
    }

    private static Map<String, Object> describe(SavedValues saved) {
        final var content = saved.values();
        final var values = new LinkedHashMap<String, Object>();
        values.put("name", saved.name());
        values.put("endpoint", saved.endpoint());
        values.put("parameters", content.parameters().isEmpty() ? null : content.parameters());
        values.put("headers", content.headers().isBlank() ? null : content.headers());
        values.put("body", content.body());
        return values;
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
    private static List<Path> findTexts(Path directory) {
        final var files = new ArrayList<Path>();
        files.add(directory.resolve(WORKSPACE_FILE));
        for (final var folder : list(directory.resolve(APIS), Files::isDirectory)) {
            files.add(folder.resolve(API_FILE));
            files.addAll(list(folder.resolve(ENVIRONMENTS), file -> name(file).endsWith(EXTENSION)));
            files.addAll(list(folder.resolve(VALUES), file -> name(file).endsWith(EXTENSION)));
        }
        return files;
    }

    /**
     * @param unreadable gets the files which cannot be read, with the reason. The others can still be used
     */
    private static Map<Path, String> readTexts(Path directory, Map<Path, String> unreadable) {
        final var texts = new LinkedHashMap<Path, String>();
        findTexts(directory).forEach(file -> {
            try {
                final var text = TextFiles.read(file);
                if (text != null) {
                    texts.put(file, text);
                }
            } catch (ApiException exception) {
                unreadable.put(file, exception.getMessage());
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

    private static Path partFile(Path folder, String kind, String id) {
        return folder.resolve(kind).resolve(checkName(id) + EXTENSION);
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
