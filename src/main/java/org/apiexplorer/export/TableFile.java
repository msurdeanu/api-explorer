package org.apiexplorer.export;

import org.apiexplorer.domain.ApiException;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Saves a table in a file, as CSV or for Excel, as the extension of the file says.
 */
public final class TableFile {

    public static final String CSV = ".csv";
    public static final String EXCEL = ".xlsx";

    private TableFile() {
    }

    /**
     * Goes through another file, so that the previous one stays whole when this one cannot be written.
     *
     * @return how many values were cut, because they are longer than Excel allows
     */
    public static int write(ExportTable table, Path file) {
        Path temporary = null;
        try {
            temporary = Files.createTempFile(file.toAbsolutePath().getParent(), "export", ".tmp");
            final var cut = writeAs(table, temporary, hasExtension(file, CSV));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            return cut;
        } catch (IOException exception) {
            throw new ApiException("The file could not be saved. Is it open in another program? " + file, exception);
        } finally {
            delete(temporary);
        }
    }

    public static boolean hasExtension(Path file, String extension) {
        return String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT).endsWith(extension);
    }

    private static int writeAs(ExportTable table, Path file, boolean csv) throws IOException {
        try (var out = new BufferedOutputStream(Files.newOutputStream(file))) {
            if (csv) {
                CsvWriter.write(table, out);
                return 0;
            }
            return ExcelWriter.write(table, out);
        }
    }

    private static void delete(Path temporary) {
        try {
            if (temporary != null) {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException ignored) {
            // Only a file which is of no use to anybody stays there
        }
    }

}
