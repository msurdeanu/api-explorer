package org.apiexplorer.domain;

import java.net.URI;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * An API of a workspace.
 *
 * @param id           the name of its directory. It stays the same when the API is renamed
 * @param name         empty until the title of the document is known
 * @param source       the address of the document, or the name of a file in the directory of the API
 * @param copy         the name of the file with a copy of the document, or an empty text
 * @param environments may be empty until the document is read, because it has the servers
 * @param values       the saved values of its endpoints, in the order of their names
 */
public record Api(String id, String name, String source, String copy, List<Environment> environments, List<SavedValues> values) {

    /**
     * A new API, for which no values are saved yet.
     */
    public Api(String id, String name, String source, String copy, List<Environment> environments) {
        this(id, name, source, copy, environments, List.of());
    }

    public boolean isRemote() {
        return isRemote(source);
    }

    public static boolean isRemote(String source) {
        return source.matches("(?i)https?://.*");
    }

    /**
     * The name shown to the user.
     */
    public String label() {
        return name.isBlank() ? describe(source) : name;
    }

    public Api withName(String newName) {
        return new Api(id, newName, source, copy, environments, values);
    }

    public Api withEnvironments(List<Environment> newEnvironments) {
        return new Api(id, name, source, copy, newEnvironments, values);
    }

    public Api withDocument(String newSource, String newCopy) {
        return new Api(id, name, newSource, newCopy, environments, values);
    }

    public Api withValues(Collection<SavedValues> newValues) {
        final var sorted = newValues.stream()
            .sorted(Comparator.comparing(SavedValues::name, String.CASE_INSENSITIVE_ORDER).thenComparing(SavedValues::endpoint)).toList();
        return new Api(id, name, source, copy, environments, sorted);
    }

    /**
     * A short name for a document which has none.
     */
    public static String describe(String source) {
        try {
            final var host = isRemote(source) ? URI.create(source).getHost() : null;
            return host == null ? source : host;
        } catch (IllegalArgumentException ignored) {
            // The user may correct the address
            return source;
        }
    }

}
