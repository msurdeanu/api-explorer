package org.apiexplorer.storage;

import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.RequestValues;
import org.apiexplorer.domain.SavedValues;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceArchiveTest {

    private static final String MAIN = "version: 1\nname: Team\n";

    @TempDir
    private Path directory;
    private final WorkspaceFiles files = new WorkspaceFiles();
    private final WorkspaceArchive archive = new WorkspaceArchive(files);

    @Test
    void bringsAWorkspaceToSomebodyElse() throws IOException {
        final var source = directory.resolve("source");
        final var api = new Api("orders", "Orders", "openapi.json", "",
            List.of(new Environment("test", "TEST", "https://x", Map.of("id", "7"), List.of("token"), false)))
            .withValues(List.of(new SavedValues("client", "Client", "GET /orders", new RequestValues(Map.of("query", Map.of("id", "7")), "", null))));
        files.create(source, "Team");
        files.writeDocument(source, "orders", "openapi.json", "{\"a\": \"ș\"}");
        files.write(source, null, api);
        Files.writeString(source.resolve("private.txt"), "mine");

        archive.write(files.read(source), directory.resolve("team.zip"));
        archive.extract(directory.resolve("team.zip"), directory.resolve("target"));

        final var workspace = files.read(directory.resolve("target"));
        assertThat(workspace.name()).isEqualTo("Team");
        assertThat(workspace.apis()).containsExactly(api);
        assertThat(files.readDocument(directory.resolve("target"), "orders", "openapi.json")).isEqualTo("{\"a\": \"ș\"}");
        assertThat(directory.resolve("target/private.txt")).doesNotExist();
    }

    @Test
    void takesOutOnlyWhatBelongsToAWorkspace() throws IOException {
        final var zip = zip("team/workspace.yaml", "team/apis/orders/api.yaml", "team/apis/../../../evil.yaml", "team/../evil.yaml", "team/apis/orders/run.bat",
            "team/apis/orders/environments/../../../../evil.yaml", "team/.git/config.yaml", "/evil.yaml", "team/apis/orders/environments/test.yaml",
            "team/apis/orders/values/client.yaml", "team/apis/orders/others/client.yaml");

        archive.extract(zip, directory.resolve("a/b/target"));

        try (var found = Files.walk(directory)) {
            assertThat(found.filter(Files::isRegularFile).map(file -> directory.relativize(file).toString().replace('\\', '/')))
                .containsExactlyInAnyOrder("test.zip", "a/b/target/workspace.yaml", "a/b/target/apis/orders/api.yaml",
                    "a/b/target/apis/orders/environments/test.yaml", "a/b/target/apis/orders/values/client.yaml");
        }
    }

    @Test
    void refusesOtherArchives() throws IOException {
        final var other = zip("a.json");
        final var broken = Files.writeString(directory.resolve("broken.zip"), "not a zip");

        assertThatThrownBy(() -> archive.extract(other, directory.resolve("x"))).isInstanceOf(ApiException.class).hasMessageContaining("workspace.yaml");
        assertThatThrownBy(() -> archive.extract(broken, directory.resolve("x"))).isInstanceOf(ApiException.class);
        assertThat(directory.resolve("x")).doesNotExist();
    }

    private Path zip(String... names) throws IOException {
        final var file = directory.resolve("test.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (final var name : names) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(MAIN.getBytes(StandardCharsets.UTF_8));
            }
        }
        return file;
    }

}
