package org.apiexplorer.storage;

import org.apiexplorer.domain.ApiException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Reads and writes whole files.
 */
final class TextFiles {

    private TextFiles() {
    }

    /**
     * The text of a file, or null when there is no such file.
     */
    static String read(Path file) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return Files.readString(file);
        } catch (IOException exception) {
            throw new ApiException("The file could not be read: " + file, exception);
        }
    }

    /**
     * Goes through another file, so that a file is never left half written.
     */
    static void write(Path file, String text) {
        final var temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(temporary, text);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new ApiException("The file could not be saved: " + file, exception);
        }
    }

    static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException exception) {
            throw new ApiException("The file could not be deleted: " + file, exception);
        }
    }

}
