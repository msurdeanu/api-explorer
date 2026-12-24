package org.apiexplorer.domain;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What is filled in the form of an endpoint, as it was written, so with its {@code {{variables}}}.
 *
 * @param parameters the texts by the names of their parameters, inside the place where they go, such as {@code path}. The
 *                   empty ones and the files are not there
 * @param headers    those written by hand, each on its line
 * @param body       the body when it is a text, or null
 */
public record RequestValues(Map<String, Map<String, String>> parameters, String headers, String body) {

    private static final Pattern SECRET = Pattern.compile("(?i).*(authorization|cookie|passw|secret|token|api[-_]?key|credential).*");
    private static final Pattern PROPERTY = Pattern.compile("\"([^\"\\\\]{1,80})\"\\s*:\\s*\"([^\"]*)");

    public RequestValues {
        final var present = new LinkedHashMap<String, Map<String, String>>();
        parameters.forEach((place, texts) -> {
            final var filled = new LinkedHashMap<>(texts);
            filled.values().removeIf(String::isEmpty);
            if (!filled.isEmpty()) {
                present.put(place, filled);
            }
        });
        parameters = present;
        // As in the fields of a form, whatever the system uses
        body = body == null ? null : body.replace("\r\n", "\n");
    }

    /**
     * The names of what looks like a password or a token, by its name. A variable in place of the value does not count.
     */
    public List<String> findSecrets() {
        final var found = new LinkedHashSet<String>();
        parameters.values().forEach(texts -> texts.forEach((name, text) -> addSecret(found, name, text)));
        headers.lines().filter(line -> line.indexOf(':') > 0)
            .forEach(line -> addSecret(found, line.substring(0, line.indexOf(':')).strip(), line.substring(line.indexOf(':') + 1)));
        if (body != null) {
            final var properties = PROPERTY.matcher(body);
            while (properties.find()) {
                addSecret(found, properties.group(1), properties.group(2));
            }
        }
        return List.copyOf(found);
    }

    private static void addSecret(Set<String> found, String name, String text) {
        if (!text.isBlank() && !text.contains("{{") && SECRET.matcher(name).matches()) {
            found.add(name);
        }
    }

}
