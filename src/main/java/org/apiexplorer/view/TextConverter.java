package org.apiexplorer.view;

import javafx.util.StringConverter;
import lombok.RequiredArgsConstructor;

import java.util.function.Function;

/**
 * Shows the values of a list which cannot be typed in.
 */
@RequiredArgsConstructor
final class TextConverter<T> extends StringConverter<T> {

    private final Function<T, String> format;

    @Override
    public String toString(T value) {
        return value == null ? "" : format.apply(value);
    }

    @Override
    public T fromString(String text) {
        throw new UnsupportedOperationException("The value cannot be typed in");
    }

}
