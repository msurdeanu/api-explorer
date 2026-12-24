package org.apiexplorer.domain;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The endpoints of an API which a user wants to find at once, each as its method and its path, such as
 * {@code GET /orders/{id}}. One which the document does not have now may come back in another version of it.
 *
 * @param favorites those marked by the user, the last one marked at the end
 * @param recent    the last ones which were sent, the newest first. A favorite is never among them
 */
public record HandyEndpoints(List<String> favorites, List<String> recent) {

    public static final HandyEndpoints NONE = new HandyEndpoints(List.of(), List.of());

    private static final int MAX_RECENT = 8;

    public HandyEndpoints {
        favorites = favorites == null ? List.of() : List.copyOf(favorites);
        recent = recent == null ? List.of() : List.copyOf(recent);
    }

    public boolean isFavorite(String endpoint) {
        return favorites.contains(endpoint);
    }

    public HandyEndpoints withFavorite(String endpoint) {
        return isFavorite(endpoint) ? this
            : new HandyEndpoints(Stream.concat(favorites.stream(), Stream.of(endpoint)).toList(), without(recent, endpoint));
    }

    public HandyEndpoints withoutFavorite(String endpoint) {
        return new HandyEndpoints(without(favorites, endpoint), recent);
    }

    /**
     * Puts an endpoint which is sent before the other recent ones, unless it is a favorite.
     */
    public HandyEndpoints withRecent(String endpoint) {
        return isFavorite(endpoint) ? this
            : new HandyEndpoints(favorites, Stream.concat(Stream.of(endpoint), without(recent, endpoint).stream()).limit(MAX_RECENT).toList());
    }

    private static List<String> without(List<String> endpoints, String removed) {
        return endpoints.stream().filter(Predicate.not(removed::equals)).toList();
    }

}
