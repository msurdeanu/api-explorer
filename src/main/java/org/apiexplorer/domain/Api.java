package org.apiexplorer.domain;

import java.net.URI;
import java.util.List;

/**
 * An API of a workspace.
 *
 * @param id           the name of its directory. It stays the same when the API is renamed
 * @param name         empty until the title of the document is known
 * @param source       the address of the document, or the name of a file in the directory of the API
 * @param copy         the name of the file with a copy of the document, or an empty text
 * @param environments may be empty until the document is read, because it has the servers
 */
public record Api(String id, String name, String source, String copy, List<Environment> environments) {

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
        return new Api(id, newName, source, copy, environments);
    }

    public Api withEnvironments(List<Environment> newEnvironments) {
        return new Api(id, name, source, copy, newEnvironments);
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
