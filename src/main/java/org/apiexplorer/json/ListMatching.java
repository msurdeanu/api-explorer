package org.apiexplorer.json;

/**
 * How the items of two lists are put side by side.
 *
 * @param property the property which identifies an item, when the mode is by property
 */
public record ListMatching(Mode mode, String property) {

    public static final ListMatching AUTOMATIC = new ListMatching(Mode.AUTOMATIC, "");
    public static final ListMatching POSITION = new ListMatching(Mode.POSITION, "");

    public static ListMatching by(String property) {
        return new ListMatching(Mode.PROPERTY, property);
    }

    public enum Mode {
        /** By a usual identifier which the two lists have in common, else by the items which are the same. */
        AUTOMATIC,
        POSITION,
        /** As the automatic one for the lists which cannot be matched by the property. */
        PROPERTY
    }

}
