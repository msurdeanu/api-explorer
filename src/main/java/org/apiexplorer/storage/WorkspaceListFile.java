package org.apiexplorer.storage;

import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.HandyEndpoints;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The file {@code workspaces.yaml}: the workspaces of this user, and what was in use in each of them. None of these are of
 * interest to others, so they are not in the workspace.
 */
@Slf4j
public class WorkspaceListFile {

    private static final String FAVORITES = "favorites";
    private static final String RECENT = "recent";

    private final Path file;
    /** The same, as it was written by an older version. */
    private final Path oldFile;

    public WorkspaceListFile(DataDirectory dataDirectory) {
        file = dataDirectory.resolve("workspaces.yaml");
        oldFile = dataDirectory.resolve("workspaces.json");
    }

    /**
     * What was saved, or nothing at the first start.
     */
    public synchronized Optional<Content> read() {
        try {
            final var text = TextFiles.read(file);
            return text == null ? readOld() : Optional.of(parse(YamlText.read(text)));
        } catch (ApiException exception) {
            log.warn("The list of the workspaces could not be read. It is kept in {}.broken", file, exception);
            TextFiles.keepBroken(file);
            return Optional.empty();
        }
    }

    public synchronized void write(Content content) {
        final var workspaces = new ArrayList<Map<String, Object>>();
        content.workspaces().forEach((directory, entry) -> {
            final var values = new LinkedHashMap<String, Object>();
            values.put("directory", directory);
            values.put("name", entry.name());
            if (entry.api() != null) {
                values.put("api", entry.api());
            }
            if (!entry.environments().isEmpty()) {
                values.put("environments", entry.environments());
            }
            putEndpoints(values, FAVORITES, entry.endpoints(), HandyEndpoints::favorites);
            putEndpoints(values, RECENT, entry.endpoints(), HandyEndpoints::recent);
            workspaces.add(values);
        });
        final var values = new LinkedHashMap<String, Object>();
        values.put("current", content.current());
        values.put("workspaces", workspaces);
        TextFiles.write(file, YamlText.update(null, values));
    }

    private static Content parse(Map<String, Object> values) {
        final var workspaces = new LinkedHashMap<String, Entry>();
        YamlText.maps(values, "workspaces").forEach(entry -> workspaces.put(readDirectory(entry, "directory"),
            new Entry(YamlText.text(entry, "name"), emptyToNull(YamlText.text(entry, "api")), YamlText.textMap(entry, "environments"),
                readEndpoints(entry))));
        workspaces.remove("");
        return new Content(emptyToNull(readDirectory(values, "current")), workspaces);
    }

    /**
     * An empty text also for what cannot be a directory, which only somebody who edits the file can write.
     */
    private static String readDirectory(Map<String, Object> values, String name) {
        final var text = YamlText.text(values, name);
        try {
            return Path.of(text).toString();
        } catch (InvalidPathException exception) {
            log.warn("Not a directory: {}", text, exception);
            return "";
        }
    }

    private static void putEndpoints(Map<String, Object> values, String name, Map<String, HandyEndpoints> endpoints,
                                     Function<HandyEndpoints, List<String>> list) {
        final var byApi = new LinkedHashMap<String, List<String>>();
        endpoints.forEach((api, found) -> byApi.put(api, list.apply(found)));
        byApi.values().removeIf(List::isEmpty);
        if (!byApi.isEmpty()) {
            values.put(name, byApi);
        }
    }

    private static Map<String, HandyEndpoints> readEndpoints(Map<String, Object> entry) {
        final var favorites = YamlText.textsMap(entry, FAVORITES);
        final var recent = YamlText.textsMap(entry, RECENT);
        final var apis = new LinkedHashSet<>(favorites.keySet());
        apis.addAll(recent.keySet());
        final var endpoints = new LinkedHashMap<String, HandyEndpoints>();
        apis.forEach(api -> endpoints.put(api, new HandyEndpoints(favorites.get(api), recent.get(api))));
        return endpoints;
    }

    private static String emptyToNull(String text) {
        return text.isEmpty() ? null : text;
    }

    /**
     * Takes over the file of an older version, which had the same content as JSON.
     */
    private Optional<Content> readOld() {
        final var text = TextFiles.read(oldFile);
        if (text == null) {
            return Optional.empty();
        }
        try {
            final var content = JsonMapper.builder().build().readValue(text, Content.class);
            write(content);
            TextFiles.delete(oldFile);
            return Optional.of(content);
        } catch (JacksonException exception) {
            log.warn("The list of the workspaces could not be read from {}.", oldFile, exception);
            return Optional.empty();
        }
    }

    /**
     * The whole file.
     *
     * @param current    the directory of the workspace in use
     * @param workspaces by their directories
     */
    public record Content(String current, Map<String, Entry> workspaces) {

        public Content {
            workspaces = workspaces == null ? new LinkedHashMap<>() : new LinkedHashMap<>(workspaces);
        }

    }

    /**
     * A workspace of the list.
     *
     * @param api          the id of the API in use, or null
     * @param environments the id of the environment in use of each API
     * @param endpoints    the favorite and the recent endpoints of each API which has some
     */
    public record Entry(String name, String api, Map<String, String> environments, Map<String, HandyEndpoints> endpoints) {

        public static final Entry NONE = new Entry("", null, null, null);

        public Entry {
            environments = environments == null ? Map.of() : environments;
            endpoints = endpoints == null ? Map.of() : endpoints;
        }

        public Entry withName(String newName) {
            return new Entry(newName, api, environments, endpoints);
        }

        public Entry withApi(String apiId) {
            return new Entry(name, apiId, environments, endpoints);
        }

        public Entry withEnvironment(String apiId, String environmentId) {
            final var changed = new LinkedHashMap<>(environments);
            changed.put(apiId, environmentId);
            return new Entry(name, api, changed, endpoints);
        }

        public Entry withEndpoints(String apiId, HandyEndpoints newEndpoints) {
            final var changed = new LinkedHashMap<>(endpoints);
            changed.put(apiId, newEndpoints);
            changed.values().removeIf(HandyEndpoints.NONE::equals);
            return new Entry(name, api, environments, changed);
        }

    }

}
