package org.apiexplorer.storage;

import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.SettingKey;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The file {@code settings.yaml}. It is read every time, so a change made by hand counts at once, and saving a value
 * leaves the comments and the other values as they are.
 */
@Slf4j
public class SettingsFile {

    private static final String HEADER = "# The settings of API Explorer. They can also be changed by hand.\n";

    private final Path file;
    /** What was read last, to understand it again only after a change. */
    private String text;
    private Map<String, Object> sections = Map.of();
    private String problem = "";

    public SettingsFile(DataDirectory dataDirectory) {
        file = dataDirectory.resolve("settings.yaml");
        if (!Files.exists(file)) {
            bringOldSettings(new OldSettingsFile(dataDirectory));
        }
    }

    public Path path() {
        return file;
    }

    /**
     * What is wrong with the file, or an empty text. Until it is corrected, there are no values.
     */
    public synchronized String problem() {
        load();
        return problem;
    }

    public synchronized Optional<String> read(SettingKey key) {
        load();
        final var value = sections.get(key.getSection()) instanceof Map<?, ?> section ? section.get(key.getKey()) : null;
        return switch (value) {
            case null -> Optional.empty();
            case List<?> values -> Optional.of(values.stream().map(String::valueOf).collect(Collectors.joining(", ")));
            default -> Optional.of(value.toString().strip());
        };
    }

    public synchronized void write(Map<SettingKey, String> values) {
        load();
        if (!problem.isEmpty()) {
            throw new ApiException(problem);
        }
        final var changed = new LinkedHashMap<String, Map<String, Object>>();
        values.forEach((key, value) -> changed.computeIfAbsent(key.getSection(), this::copySection)
            .put(key.getKey(), "true".equals(value) || "false".equals(value) ? Boolean.valueOf(value) : value));
        TextFiles.write(file, YamlText.update(text == null ? HEADER : text, new LinkedHashMap<>(changed)));
    }

    private Map<String, Object> copySection(String name) {
        final var copy = new LinkedHashMap<String, Object>();
        if (sections.get(name) instanceof Map<?, ?> section) {
            section.forEach((key, value) -> copy.put(String.valueOf(key), value));
        }
        return copy;
    }

    private void load() {
        final var before = problem;
        try {
            final var current = TextFiles.read(file);
            if (problem.isEmpty() && Objects.equals(current, text)) {
                return;
            }
            text = current;
            sections = current == null ? Map.of() : YamlText.read(current);
            problem = "";
        } catch (ApiException exception) {
            // Not a reason to stop the application
            sections = Map.of();
            problem = "There is a mistake in " + file + ", so the default settings are used. " + exception.getMessage();
            if (!problem.equals(before)) {
                log.warn("The default settings are used.", exception);
            }
        }
    }

    private void bringOldSettings(OldSettingsFile old) {
        try {
            final var values = new EnumMap<SettingKey, String>(SettingKey.class);
            for (final var key : SettingKey.values()) {
                old.read(key.getSection(), key.getKey()).ifPresent(value -> values.put(key, value));
            }
            if (!values.isEmpty()) {
                write(values);
            }
        } catch (ApiException exception) {
            log.warn("The settings of settings.ini could not be brought.", exception);
        }
    }

}
