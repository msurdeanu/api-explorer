package org.apiexplorer.storage;

import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The file {@code workspaces.yaml}: the workspaces of this user, and what was in use in each of them. None of these are of
 * interest to others, so they are not in the workspace.
 */
@Slf4j
public class WorkspaceListFile {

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
        final var text = TextFiles.read(file);
        if (text == null) {
            return readOld();
        }
        try {
            return Optional.of(parse(YamlText.read(text)));
        } catch (ApiException exception) {
            log.warn("The list of the workspaces could not be read. It is kept in {}.broken", file, exception);
            TextFiles.write(file.resolveSibling(file.getFileName() + ".broken"), text);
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
            workspaces.add(values);
        });
        final var values = new LinkedHashMap<String, Object>();
        values.put("current", content.current());
        values.put("workspaces", workspaces);
        TextFiles.write(file, YamlText.update(null, values));
    }

    private static Content parse(Map<String, Object> values) {
        final var workspaces = new LinkedHashMap<String, Entry>();
        YamlText.maps(values, "workspaces").forEach(entry -> workspaces.put(YamlText.text(entry, "directory"),
            new Entry(YamlText.text(entry, "name"), emptyToNull(YamlText.text(entry, "api")), YamlText.textMap(entry, "environments"))));
        return new Content(emptyToNull(YamlText.text(values, "current")), workspaces);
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
     */
    public record Entry(String name, String api, Map<String, String> environments) {

        public Entry {
            environments = environments == null ? Map.of() : environments;
        }

    }

}
