package org.apiexplorer.storage;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.EnvironmentList;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The file {@code environments.json}, where the environments were kept before there were workspaces. It is only read.
 */
public class EnvironmentFile {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final Path file;

    public EnvironmentFile(DataDirectory dataDirectory) {
        file = dataDirectory.resolve("environments.json");
    }

    /**
     * The environments of each document, by the address of the document.
     */
    public Map<String, EnvironmentList> readAll() {
        final var text = TextFiles.read(file);
        if (text == null) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(text, new TypeReference<LinkedHashMap<String, EnvironmentList>>() { });
        } catch (JacksonException exception) {
            throw new ApiException("The environments saved before could not be read, and are still in " + file, exception);
        }
    }

}
