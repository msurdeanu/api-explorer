package org.apiexplorer.service;

import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.EnvironmentSecrets;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.domain.Workspace;
import org.apiexplorer.http.HttpClients;
import org.apiexplorer.openapi.ApiDocument;
import org.apiexplorer.openapi.DocumentLoader;
import org.apiexplorer.openapi.LoadedDocument;
import org.apiexplorer.openapi.OpenApiParser;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.EnvironmentFile;
import org.apiexplorer.storage.OldSettingsFile;
import org.apiexplorer.storage.SecretCipher;
import org.apiexplorer.storage.SecretsFile;
import org.apiexplorer.storage.SettingsFile;
import org.apiexplorer.storage.WorkspaceArchive;
import org.apiexplorer.storage.WorkspaceFiles;
import org.apiexplorer.storage.WorkspaceListFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceServiceTest {

    /** Nothing answers there. */
    private static final String REMOTE = "http://127.0.0.1:1/v3/api-docs";
    private static final String DOCUMENT = """
        {"openapi": "3.0.0", "info": {"title": "Shop API"}, "paths": {},
         "servers": [{"url": "http://localhost:8080"}, {"url": "https://x.test/v1"}, {"url": "http://x.test/v1"}]}""";

    @TempDir
    private Path directory;
    private SecretService secretService;
    private DocumentLoader loader;
    private ApiService apiService;
    private WorkspaceService service;

    @BeforeEach
    void createServices() {
        final var data = new DataDirectory(directory.resolve("data"));
        final var files = new WorkspaceFiles();
        final var settingService = new SettingService(new SettingsFile(data));
        loader = new DocumentLoader(new HttpClients(settingService), new OpenApiParser());
        secretService = new SecretService(new SecretsFile(data, new SecretCipher()));
        apiService = new ApiService(loader, files, secretService);
        final var first = new FirstWorkspace(files, new EnvironmentFile(data), new OldSettingsFile(data), loader);
        service = new WorkspaceService(files, new WorkspaceListFile(data), new WorkspaceArchive(files), first, secretService, data);
    }

    @Test
    void bringsWhatWasThereBeforeWorkspaces() throws IOException {
        final var file = Files.writeString(directory.resolve("shop.json"), DOCUMENT);
        Files.writeString(directory.resolve("data/settings.ini"),
            "[documents]\nrecent = " + (REMOTE + "\n" + file + "\n" + directory.resolve("missing.json")).replace("\\", "\\\\").replace("\n", "\\n"));
        final var old = """
            {"%s": {"selectedId": "2", "environments": [
              {"id": "1", "name": "DEV", "server": "https://dev.test", "variables": {"id": "7"}, "production": false},
              {"id": "2", "name": "PROD", "server": "https://prod.test", "variables": {}, "production": true}]}}""".formatted(REMOTE);
        Files.writeString(directory.resolve("data/environments.json"), old);

        final var workspace = service.openLast();

        assertThat(workspace.name()).isEqualTo("Personal");
        assertThat(workspace.apis()).containsExactly(
            new Api("127-0-0-1", "", REMOTE, "", List.of(new Environment("dev", "DEV", "https://dev.test", Map.of("id", "7"), List.of(), false),
                new Environment("prod", "PROD", "https://prod.test", Map.of(), List.of(), true))),
            new Api("shop-json", "Shop API", "openapi.json", "", List.of()));
        assertThat(workspace.problems()).singleElement().asString().contains("missing.json");
        assertThat(service.findApi(workspace.directory())).contains("127-0-0-1");
        assertThat(service.findEnvironment(workspace.directory(), "127-0-0-1")).isEqualTo("prod");
        assertThat(directory.resolve("data/environments.json")).hasContent(old);

        // Only once
        assertThat(service.openLast().problems()).isEmpty();
        assertThat(service.findAll()).containsExactly(new WorkspaceService.Known(workspace.directory(), "Personal"));
    }

    @Test
    void takesOverTheOldListOfWorkspaces() throws IOException {
        final var team = service.create(directory.resolve("team"), "Team").directory();
        final var other = service.create(directory.resolve("team2"), "Other").directory();
        Files.delete(directory.resolve("data/workspaces.yaml"));
        final var old = Files.writeString(directory.resolve("data/workspaces.json"), """
            {"current": "%s", "workspaces": {"%s": {"name": "Team", "api": null, "environments": {}},
             "%s": {"name": "Other", "api": "shop", "environments": {"shop": "test"}}}}""".formatted(escape(team), escape(team), escape(other)));

        assertThat(service.openLast().name()).isEqualTo("Team");
        assertThat(service.findApi(team)).isEmpty();
        assertThat(service.findApi(other)).contains("shop");
        assertThat(service.findEnvironment(other, "shop")).isEqualTo("test");
        assertThat(service.findAll()).extracting(WorkspaceService.Known::name).containsExactly("Other", "Team");
        assertThat(old).doesNotExist();
        assertThat(directory.resolve("data/workspaces.yaml")).content().startsWith("current: ").contains("    name: Other\n    api: shop\n");
    }

    @Test
    void startsAgainWhenTheListCannotBeRead() throws IOException {
        final var list = directory.resolve("data/workspaces.yaml");
        for (final var wrong : List.of("current: [", "current: Bra\u00BAov")) {
            Files.write(list, wrong.getBytes(StandardCharsets.ISO_8859_1));

            assertThat(service.findAll()).isEmpty();
            assertThat(service.openLast().name()).isEqualTo("Personal");

            assertThat(service.findAll()).extracting(WorkspaceService.Known::name).containsExactly("Personal");
            assertThat(directory.resolve("data/workspaces.yaml.broken")).hasBinaryContent(wrong.getBytes(StandardCharsets.ISO_8859_1));
        }
    }

    @Test
    void startsWithoutAnythingToBring() {
        assertThat(service.openLast().apis()).isEmpty();
    }

    @Test
    void addsADocumentFromAFile() throws Exception {
        final var file = Files.writeString(directory.resolve("shop.json"), DOCUMENT);
        final var empty = service.create(directory.resolve("team"), "Team");

        final var added = apiService.add(empty, "", apiService.load(file.toString()));
        Files.delete(file);

        assertThat(added.api().id()).isEqualTo("shop-api");
        assertThat(added.api().source()).isEqualTo("openapi.json");
        assertThat(added.api().environments()).extracting(Environment::name).containsExactly("Local", "x.test", "http://x.test/v1");
        final var workspace = service.open(directory.resolve("team"));
        assertThat(workspace.apis()).containsExactly(added.api());
        assertThat(directory.resolve("team/apis/shop-api/openapi.json")).hasContent(DOCUMENT);
        assertThat(apiService.open(workspace.directory(), added.api()).document().title()).isEqualTo("Shop API");
        // The second one with the same name
        assertThat(apiService.add(workspace, "Shop API", new LoadedDocument(document(workspace), DOCUMENT)).api().id()).isEqualTo("shop-api-2");
    }

    @Test
    void usesTheCopyWhenTheServerIsStopped() throws Exception {
        final var empty = service.create(directory.resolve("team"), "Team");
        final var loaded = loader.parse(REMOTE, DOCUMENT, URI.create(REMOTE));
        final var added = apiService.add(empty, "Shop", loaded);
        assertThatThrownBy(() -> apiService.open(empty.directory(), added.api())).isInstanceOf(ApiException.class);

        final var workspace = apiService.saveCopy(added.workspace(), added.api(), loaded);
        final var api = workspace.apis().getFirst();
        final var opened = apiService.open(workspace.directory(), api);

        assertThat(opened.document().title()).isEqualTo("Shop API");
        assertThat(opened.notice()).contains("copy");
        assertThat(apiService.deleteCopy(workspace, api).apis()).containsExactly(added.api());
        assertThat(directory.resolve("team/apis/shop/openapi.json")).doesNotExist();
    }

    @Test
    void keepsTheSecretsOutOfTheWorkspace() throws IOException {
        final var team = service.create(directory.resolve("team"), "Team").directory();
        final var other = service.create(directory.resolve("team2"), "Other").directory();
        final var secrets = new EnvironmentSecrets("https://x", Map.of("token", "s3cret"), Map.of("bearer", "abc"), Map.of());
        secretService.save(team, "shop", Map.of("test", secrets));
        secretService.save(other, "shop", Map.of("test", secrets));

        assertThat(secretService.find(team, "shop", "test")).isEqualTo(secrets);
        assertThat(secretService.find(team, "shop", "dev").hasNone()).isTrue();
        assertThat(secrets.toString()).doesNotContain("s3cret", "abc");
        try (var written = Files.walk(directory)) {
            assertThat(written.filter(Files::isRegularFile)).noneMatch(file -> file.toString().endsWith(".yaml") && read(file).contains("s3cret"));
        }

        service.forget(team);
        assertThat(secretService.find(team, "shop", "test").hasNone()).isTrue();
        assertThat(secretService.find(other, "shop", "test")).isEqualTo(secrets);
        assertThat(service.findAll()).extracting(WorkspaceService.Known::name).containsExactly("Other");
        assertThat(team).isNotEmptyDirectory();
    }

    @Test
    void keepsTheFavoriteAndTheRecentEndpoints() {
        final var team = service.create(directory.resolve("team"), "Team").directory();
        final var other = service.create(directory.resolve("team2"), "Other").directory();
        final var endpoints = new HandyEndpoints(List.of("GET /orders/{id}", "POST /orders"), List.of("GET /orders"));
        service.saveEndpoints(team, "shop", endpoints);
        service.saveEndpoints(team, "crm", new HandyEndpoints(List.of(), List.of("GET /customers")));

        // What else is in use does not lose them
        service.selectApi(team, "shop");
        service.selectEnvironment(team, "shop", "test");
        service.open(team);

        assertThat(service.findEndpoints(team, "shop")).isEqualTo(endpoints);
        assertThat(service.findEndpoints(team, "crm").recent()).containsExactly("GET /customers");
        assertThat(service.findEnvironment(team, "shop")).isEqualTo("test");
        assertThat(service.findEndpoints(other, "shop")).isEqualTo(HandyEndpoints.NONE);
        assertThat(directory.resolve("data/workspaces.yaml")).content().contains("""
                favorites:
                  shop:
                    - GET /orders/{id}
                    - POST /orders
                recent:
                  shop:
                    - GET /orders
                  crm:
                    - GET /customers
            """);

        service.saveEndpoints(team, "crm", HandyEndpoints.NONE);
        service.saveEndpoints(team, "shop", HandyEndpoints.NONE);
        assertThat(directory.resolve("data/workspaces.yaml")).content().doesNotContain("favorites", "recent");
    }

    @Test
    void importsAnArchiveNextToOtherFolders() {
        final var workspace = service.create(directory.resolve("team"), "Team");
        service.exportArchive(workspace, directory.resolve("team.zip"));

        assertThat(service.importArchive(directory.resolve("team.zip"), directory).directory()).isEqualTo(directory.resolve("team-2"));
    }

    private ApiDocument document(Workspace workspace) throws InterruptedException {
        return apiService.open(workspace.directory(), workspace.apis().getFirst()).document();
    }

    private static String escape(Path path) {
        return path.toString().replace("\\", "\\\\");
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

}
