package org.apiexplorer.view;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import org.apiexplorer.openapi.Operation;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Something the user can do now, from the palette or with its keys.
 *
 * @param category what it is about, or the method of an endpoint
 * @param hint     more about it, or an empty text
 * @param keys     its keys, or null
 * @param endpoint whether it opens an endpoint
 */
record Command(String category, String name, String hint, KeyCombination keys, boolean endpoint, Runnable action) {

    static final String REQUEST = "Request";
    static final String RESPONSE = "Response";
    static final String VALUES = "Values";
    static final String TAB = "Tab";
    static final String ENVIRONMENT = "Environment";
    static final String API = "API";
    static final String WORKSPACE = "Workspace";
    static final String WINDOW = "Window";

    Command(String category, String name, Runnable action) {
        this(category, name, "", null, false, action);
    }

    static Command open(Operation operation, Runnable action) {
        return new Command(operation.method(), operation.path(), operation.summary(), null, true, action);
    }

    /**
     * The keys which are pressed together with Ctrl, or with Cmd on a Mac.
     */
    static KeyCombination shortcut(KeyCode code, KeyCombination.Modifier... others) {
        final var modifiers = Arrays.copyOf(others, others.length + 1);
        modifiers[others.length] = KeyCombination.SHORTCUT_DOWN;
        return new KeyCodeCombination(code, modifiers);
    }

    Command withKeys(KeyCombination newKeys) {
        return new Command(category, name, hint, newKeys, endpoint, action);
    }

    Command withHint(String newHint) {
        return new Command(category, name, newHint, keys, endpoint, action);
    }

    boolean isFor(KeyEvent event) {
        return keys != null && keys.match(event);
    }

    /**
     * Whether every word is somewhere in what is shown of it. The hint does not count for a request, because it has the
     * endpoint in it, and who looks for an endpoint must not send it by mistake.
     */
    boolean matches(List<String> words) {
        final var text = String.join(" ", category, name, REQUEST.equals(category) ? "" : hint).toLowerCase(Locale.ROOT);
        return words.stream().allMatch(text::contains);
    }

    /**
     * Whether every word is the beginning of one of its name.
     */
    boolean startsWith(List<String> words) {
        final var text = " " + name.toLowerCase(Locale.ROOT);
        return words.stream().allMatch(word -> text.contains(" " + word));
    }

}
