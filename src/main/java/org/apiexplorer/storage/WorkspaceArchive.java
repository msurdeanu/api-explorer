package org.apiexplorer.storage;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Workspace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * A workspace in a single zip file.
 */
@RequiredArgsConstructor
public class WorkspaceArchive {

    private static final String NAME = "[^/\\\\:*?\"<>|\\p{Cntrl}.][^/\\\\:*?\"<>|\\p{Cntrl}]*";
    /** Nothing else is taken out of an archive, which may come from anybody. */
    private static final Pattern EXPECTED = Pattern.compile("workspace\\.yaml|"
        + "apis/" + NAME + "/(" + NAME + "\\.(yaml|yml|json)|(environments|values)/" + NAME + "\\.yaml)");
    private static final long MAX_SIZE = 200_000_000;
    private static final int MAX_FILES = 10_000;

    private final WorkspaceFiles files;

    public void write(Workspace workspace, Path archive) {
        final var temporary = archive.resolveSibling(archive.getFileName() + ".tmp");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(temporary), StandardCharsets.UTF_8)) {
                for (final var file : files.findFiles(workspace)) {
                    zip.putNextEntry(new ZipEntry(workspace.directory().relativize(file).toString().replace('\\', '/')));
                    Files.copy(file, zip);
                    zip.closeEntry();
                }
            }
            Files.move(temporary, archive, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            TextFiles.delete(temporary);
            throw new ApiException("The archive could not be saved: " + archive, exception);
        }
    }

    /**
     * Takes a workspace out of an archive, in a directory which does not exist yet.
     */
    public void extract(Path archive, Path directory) {
        final var contents = read(archive);
        try {
            for (final var entry : contents.entrySet()) {
                final var target = directory.resolve(entry.getKey()).normalize();
                if (!target.startsWith(directory)) {
                    throw new ApiException("The archive has a file which does not belong to a workspace: " + entry.getKey());
                }
                Files.createDirectories(target.getParent());
                Files.write(target, entry.getValue());
            }
        } catch (IOException exception) {
            throw new ApiException("The archive could not be extracted in " + directory, exception);
        }
    }

    private static Map<String, byte[]> read(Path archive) {
        final var all = new LinkedHashMap<String, byte[]>();
        var left = MAX_SIZE;
        try (var zip = new ZipInputStream(Files.newInputStream(archive), StandardCharsets.UTF_8)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                final var name = entry.getName().replace('\\', '/');
                // The whole directory may have been archived, together with .git
                if (entry.isDirectory() || !name.endsWith(".yaml") && !name.endsWith(".yml") && !name.endsWith(".json")) {
                    continue;
                }
                final var content = zip.readNBytes((int) left + 1);
                left -= content.length;
                if (left < 0 || all.size() >= MAX_FILES) {
                    throw new ApiException("The archive is too big for a workspace.");
                }
                all.put(name, content);
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException("Not a zip file which can be read: " + archive, exception);
        }
        final var main = all.keySet().stream().filter(name -> name.matches("([^/]+/)?workspace\\.yaml")).findFirst()
            .orElseThrow(() -> new ApiException("There is no workspace.yaml in this archive, so it is not a workspace."));
        final var root = main.substring(0, main.length() - WorkspaceFiles.WORKSPACE_FILE.length());
        final var found = new LinkedHashMap<String, byte[]>();
        all.forEach((name, content) -> {
            if (name.startsWith(root) && EXPECTED.matcher(name.substring(root.length())).matches()) {
                found.put(name.substring(root.length()), content);
            }
        });
        return found;
    }

}
