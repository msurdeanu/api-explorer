package org.apiexplorer.view;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Keeps the answers of the endpoints as long as there is room for them. When they are too big together, the oldest ones
 * are released, but never the newest.
 */
final class KeptResponses {

    private final Map<Object, Kept> kept = new LinkedHashMap<>();

    /**
     * Adds an answer in place of the previous one of the same owner.
     *
     * @param limit how much all the answers may take together
     */
    void keep(Object owner, long size, long limit, Runnable onRelease) {
        kept.remove(owner);
        kept.put(owner, new Kept(size, onRelease));
        var total = kept.values().stream().mapToLong(Kept::size).sum();
        for (final var older : new ArrayList<>(kept.keySet())) {
            if (total <= limit || older == owner) {
                return;
            }
            final var released = kept.remove(older);
            total -= released.size;
            released.onRelease.run();
        }
    }

    void forget(Object owner) {
        kept.remove(owner);
    }

    private record Kept(long size, Runnable onRelease) {
    }

}
