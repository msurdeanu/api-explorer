package org.apiexplorer.openapi;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * An endpoint: a method on a path.
 *
 * @param body      the body, or null when there is none
 * @param accept    the formats of the answers, as the value of the {@code Accept} header
 * @param security  the names of the security schemes which count for this endpoint
 */
public record Operation(String method, String path, String id, String tag, String summary, String description, boolean deprecated,
                        List<Parameter> parameters, BodyContent body,
                        String accept, Set<String> security) {

    /**
     * What tells it apart from the others of its document, such as {@code GET /orders/{id}}. The id does not, because it may
     * be missing, or be made by the server and change together with other endpoints.
     */
    public String key() {
        return method + " " + path;
    }

    /**
     * Whether every word of the search is somewhere in the method, the path or the descriptions.
     */
    public boolean matches(String search) {
        final var text = String.join(" ", method, path, id, tag, summary).toLowerCase(Locale.ROOT);
        return search.toLowerCase(Locale.ROOT).strip().transform(words -> List.of(words.split("\\s+"))).stream().allMatch(text::contains);
    }

}
