package org.apiexplorer.domain;

import java.text.Normalizer;
import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Makes names of files which are good on any operating system.
 */
public final class FileNames {

    private static final int MAX_LENGTH = 50;
    /** Windows keeps these for its devices. */
    private static final Pattern RESERVED = Pattern.compile("con|prn|aux|nul|com\\d|lpt\\d");

    private FileNames() {
    }

    /**
     * A name such as {@code orders-api} for the text {@code Orders API}.
     *
     * @param fallback used when nothing is left of the text
     * @param taken    the names which are already in use
     */
    public static String create(String text, String fallback, Collection<String> taken) {
        final var letters = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        final var simple = letters.replaceAll("[^a-z0-9]+", "-");
        final var name = simple.substring(0, Math.min(MAX_LENGTH, simple.length())).replaceAll("^-+|-+$", "");
        final var base = name.isEmpty() ? fallback : name;
        var result = base;
        for (int i = 2; isTaken(result, taken); i++) {
            result = base + "-" + i;
        }
        return result;
    }

    private static boolean isTaken(String name, Collection<String> taken) {
        // Test.yaml and test.yaml are the same file on Windows
        return RESERVED.matcher(name).matches() || taken.stream().anyMatch(name::equalsIgnoreCase);
    }

}
