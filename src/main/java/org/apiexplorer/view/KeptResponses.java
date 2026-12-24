package org.apiexplorer.view;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Keeps the answers of the endpoints as long as there is room for them. When they are too big together, the oldest ones
 * are released, but never the newest, nor one which the user sees.
 */
final class KeptResponses {

    private final Map<Object, Kept> kept = new LinkedHashMap<>();

    /**
     * Adds an answer in place of the previous one of the same owner.
     *
     * @param limit how much all the answers may take together
     * @param shown whether the user sees it
     */
    void keep(Object owner, long size, long limit, BooleanSupplier shown, Runnable onRelease) {
        kept.remove(owner);
        kept.put(owner, new Kept(size, shown, onRelease));
        var total = kept.values().stream().mapToLong(Kept::size).sum();
        for (final var older : new ArrayList<>(kept.keySet())) {
            if (total <= limit || older == owner) {
                return;
            }
            if (!kept.get(older).shown.getAsBoolean()) {
                final var released = kept.remove(older);
                total -= released.size;
                released.onRelease.run();
            }
        }
    }

    void forget(Object owner) {
        kept.remove(owner);
    }

    private record Kept(long size, BooleanSupplier shown, Runnable onRelease) {
    }

}
