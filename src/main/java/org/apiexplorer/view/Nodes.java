package org.apiexplorer.view;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.Locale;
import java.util.Map;

/**
 * Small pieces used all over the window.
 */
final class Nodes {

    private static final Map<String, String> SHORT_METHODS = Map.of("DELETE", "DEL", "OPTIONS", "OPT");

    private Nodes() {
    }

    static Label label(String text, String... styleClasses) {
        final var label = new Label(text);
        label.getStyleClass().addAll(styleClasses);
        return label;
    }

    static Label wrapped(String text, String... styleClasses) {
        final var label = label(text, styleClasses);
        label.setWrapText(true);
        return label;
    }

    /**
     * A label which is never cut.
     */
    static Label badge(String text, String... styleClasses) {
        final var badge = label(text, styleClasses);
        badge.setMinWidth(Region.USE_PREF_SIZE);
        return badge;
    }

    static Label methodBadge(String method) {
        return badge(method, "method", "method-" + method.toLowerCase(Locale.ROOT));
    }

    /**
     * The same width for all the methods, to be put one under the other.
     */
    static Label smallMethodBadge(String method) {
        final var badge = methodBadge(method);
        badge.setText(SHORT_METHODS.getOrDefault(method, method));
        badge.getStyleClass().add("method-small");
        return badge;
    }

    static Region space() {
        final var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    static void copy(String text) {
        final var content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

}
