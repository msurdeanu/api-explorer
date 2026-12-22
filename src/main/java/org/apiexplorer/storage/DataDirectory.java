package org.apiexplorer.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The directory with everything the application keeps on the disk.
 */
public class DataDirectory {

    public static final String PROPERTY = "apiexplorer.data-directory";

    private final Path path;

    public DataDirectory(Path path) {
        this.path = path.toAbsolutePath();
        try {
            Files.createDirectories(this.path);
        } catch (IOException exception) {
            throw new UncheckedIOException("The data directory could not be created", exception);
        }
    }

    public Path resolve(String name) {
        return path.resolve(name);
    }

}
