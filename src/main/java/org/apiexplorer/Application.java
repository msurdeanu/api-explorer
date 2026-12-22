package org.apiexplorer;

import org.apiexplorer.storage.DataDirectory;
import org.slf4j.bridge.SLF4JBridgeHandler;

import java.nio.file.Path;

/**
 * The entry point. It must not extend the application class of JavaFX: Java refuses to start such a class when JavaFX
 * comes from the class path, as it does inside the executable jar. It must not have a logger either, because the log is
 * in the data directory, which is known only after the arguments are read.
 */
public class Application {

    private static final String DATA_DIRECTORY_ARGUMENT = "--" + DataDirectory.PROPERTY + "=";

    public static void main(String[] args) {
        System.setProperty(DataDirectory.PROPERTY, findDataDirectory(args).toString());
        // JavaFX and the HTTP client write to the log of Java
        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();
        javafx.application.Application.launch(DesktopApplication.class, args);
    }

    /**
     * The last argument counts, then {@code -Dapiexplorer.data-directory}, then the usual place.
     */
    static Path findDataDirectory(String... args) {
        var directory = System.getProperty(DataDirectory.PROPERTY, "");
        for (final var arg : args) {
            if (arg.startsWith(DATA_DIRECTORY_ARGUMENT)) {
                directory = arg.substring(DATA_DIRECTORY_ARGUMENT.length());
            }
        }
        return (directory.isBlank() ? Path.of(System.getProperty("user.home"), ".apiexplorer") : Path.of(directory)).toAbsolutePath();
    }

}
