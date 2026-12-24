package org.apiexplorer.storage;

import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.FileNames;
import org.apiexplorer.domain.RequestValues;
import org.apiexplorer.domain.SavedValues;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceFilesTest {

    private static final Environment TEST = new Environment("test", "TEST", "https://test.x", Map.of("zip", "007", "on", "true"), List.of("token"), false);
    private static final Environment PROD = new Environment("production", "PROD", "https://x", Map.of(), List.of(), true);
    private static final Api ORDERS = new Api("orders", "Orders", "https://x/v3/api-docs", "", List.of(TEST, PROD));

    @TempDir
    private Path directory;
    private WorkspaceFiles files;

    @BeforeEach
    void createWorkspace() {
        files = new WorkspaceFiles();
        files.create(directory, "Team: APIs");
        files.write(directory, null, ORDERS);
    }

    @Test
    void readsWhatItWrote() {
        final var workspace = new WorkspaceFiles().read(directory);

        assertThat(workspace.name()).isEqualTo("Team: APIs");
        assertThat(workspace.problems()).isEmpty();
        // Not in the order of their names
        assertThat(workspace.apis()).containsExactly(ORDERS);
    }

    @Test
    void writesFilesWhichAreEasyToRead() {
        assertThat(file("api.yaml")).content().isEqualTo("name: Orders\nsource: https://x/v3/api-docs\nenvironments:\n  - test\n  - production\n");
        assertThat(file("environments/production.yaml")).content().isEqualTo("name: PROD\nserver: https://x\nproduction: true\n");
        assertThat(file("environments/test.yaml")).content().contains("zip: 007\n", "secrets:\n  - token\n");
    }

    @Test
    void readsFilesWrittenByHand() throws IOException {
        Files.writeString(file("environments/test.yaml"), "server: https://test.x # new\nvariables:\n  version: 1.10\n  code: 007\n  on: yes\n  none:\n");

        final var workspace = files.read(directory);
        assertThat(workspace.problems()).isEmpty();
        final var environment = workspace.apis().getFirst().environments().getFirst();

        assertThat(environment.name()).isEqualTo("test");
        assertThat(environment.variables()).isEqualTo(Map.of("version", "1.10", "code", "007", "on", "yes", "none", ""));
    }

    @Test
    void changesOnlyTheFilesOfWhatChanged() throws IOException {
        Files.writeString(file("environments/test.yaml"), "# Ask Ana for the token\nname: TEST\nserver: https://test.x\nowner: Ana\n");
        final var api = files.read(directory).apis().getFirst();
        final var test = api.environments().getFirst();
        final var renamed = new Environment("production", "LIVE", "https://x", Map.of(), List.of(), true);

        files.write(directory, api, api.withEnvironments(List.of(test, renamed)));
        assertThat(file("environments/test.yaml")).content().startsWith("# Ask Ana");
        assertThat(file("environments/production.yaml")).content().startsWith("name: LIVE");

        // What the application does not know stays there
        final var moved = new Environment("test", "TEST", "https://new.x", Map.of(), List.of(), false);
        files.write(directory, files.read(directory).apis().getFirst(), api.withEnvironments(List.of(moved)));
        assertThat(file("environments/test.yaml")).content().contains("server: https://new.x", "owner: Ana", "# Ask Ana");
        assertThat(file("environments/production.yaml")).doesNotExist();
    }

    @Test
    void keepsTheCommentsOfAChangedFile() throws IOException {
        Files.writeString(file("environments/test.yaml"), "# top\nname: TEST\nserver: https://test.x # soon another\n\nvariables:\n  # of Ana\n  id: 007 # vip\n  old: 1\n");
        final var api = files.read(directory).apis().getFirst();
        final var changed = new Environment("test", "TEST", "https://new.x", Map.of("id", "007", "city", "Iași"), List.of("token"), true);

        files.write(directory, api, api.withEnvironments(List.of(changed)));

        assertThat(file("environments/test.yaml")).content().startsWith("# top\nname: TEST\nserver: https://new.x # soon another\nproduction: true\n")
            .contains("  # of Ana\n  id: 007 # vip\n", "  city: Iași\n", "secrets:\n  - token\n").doesNotContain("old");
        assertThat(new WorkspaceFiles().read(directory).apis().getFirst().environments()).containsExactly(changed);
    }

    @Test
    void doesNotReplaceWhatSomebodyElseChanged() throws IOException {
        final var api = files.read(directory).apis().getFirst();
        assertThat(files.isChanged(directory)).isFalse();
        final var pulled = "name: PROD\nserver: https://other\n";
        Files.writeString(file("environments/production.yaml"), pulled);

        assertThat(files.isChanged(directory)).isTrue();
        assertThatThrownBy(() -> files.write(directory, api, api.withName("Other").withEnvironments(List.of(TEST))))
            .isInstanceOf(ApiException.class).hasMessageContaining("apis/orders/environments/production.yaml");
        assertThat(file("environments/production.yaml")).hasContent(pulled);
        // Nothing is saved by half
        assertThat(file("api.yaml")).content().contains("name: Orders");

        files.read(directory);
        assertThat(files.isChanged(directory)).isFalse();
    }

    @Test
    void tellsWhichFileIsWrongAndKeepsIt() throws IOException {
        Files.writeString(file("environments/test.yaml"), "name: [\n");
        Files.createDirectories(directory.resolve("apis/broken"));
        Files.writeString(directory.resolve("apis/broken/api.yaml"), "name: No source\n");
        Files.createDirectories(directory.resolve("apis/notes"));

        final var workspace = files.read(directory);

        assertThat(workspace.apis()).extracting(Api::id).containsExactly("orders");
        assertThat(workspace.problems()).hasSize(2).anyMatch(problem -> problem.startsWith("apis/orders/environments/test.yaml: line "))
            .anyMatch(problem -> problem.startsWith("apis/broken/api.yaml: source is missing"));
        final var api = workspace.apis().getFirst();
        files.write(directory, api, api.withName("Renamed").withEnvironments(List.of()));
        assertThat(file("environments/test.yaml")).hasContent("name: [\n");
        assertThat(files.findEnvironmentIds(directory, "orders")).containsExactly("test");
    }

    @Test
    void opensTheRestWhenAFileCannotBeRead() throws IOException {
        // As some editors save the name Brașov
        final var notUnicode = "name: Bra\u00BAov\nserver: https://x.test\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(file("environments/other.yaml"), notUnicode);
        Files.createDirectories(directory.resolve("apis/second"));
        Files.write(directory.resolve("apis/second/api.yaml"), notUnicode);

        final var workspace = files.read(directory);

        assertThat(workspace.apis()).extracting(Api::id).containsExactly("orders");
        assertThat(workspace.apis().getFirst().environments()).extracting(Environment::id).containsExactly("test", "production");
        assertThat(workspace.problems()).hasSize(2).allMatch(problem -> problem.contains("UTF-8"))
            .anyMatch(problem -> problem.startsWith("apis/orders/environments/other.yaml: ")).anyMatch(problem -> problem.startsWith("apis/second/api.yaml: "));
        assertThat(files.isChanged(directory)).isFalse();

        Files.writeString(file("environments/other.yaml"), "name: Brașov\nserver: https://x.test\n");
        assertThat(files.isChanged(directory)).isTrue();
        assertThat(files.read(directory).problems()).hasSize(1);

        Files.write(directory.resolve("workspace.yaml"), notUnicode);
        assertThatThrownBy(() -> files.read(directory)).isInstanceOf(ApiException.class).hasMessageContaining("workspace.yaml").hasMessageContaining("UTF-8");
    }

    @Test
    void keepsTheSavedValuesInFilesOfTheirOwn() throws IOException {
        final var saved = saved("client", "Test client", "{\n  \"city\": \"Iași\"\n}");
        files.write(directory, ORDERS, ORDERS.withValues(List.of(saved)));

        assertThat(file("values/client.yaml")).content().isEqualTo("""
            name: Test client
            endpoint: POST /orders/{id}
            parameters:
              path:
                id: '{{customerId}}'
              query:
                on: yes
                code: 007
            headers: 'X-Request-Id: 42'
            body: |-
              {
                "city": "Iași"
              }
            """);
        final var read = new WorkspaceFiles().read(directory);
        assertThat(read.problems()).isEmpty();
        assertThat(read.apis().getFirst().values()).containsExactly(saved);

        // Only what is different is written again, and the comments stay
        final var text = Files.readString(file("values/client.yaml"));
        Files.writeString(file("values/client.yaml"), "# Ask Ana\n" + text.replace("code: 007", "code: 007 # the new one"));
        final var api = files.read(directory).apis().getFirst();
        files.write(directory, api, api.withValues(List.of(saved("client", "Ana", "{}"))));
        assertThat(file("values/client.yaml")).content().startsWith("# Ask Ana\nname: Ana\n").contains("code: 007 # the new one", "body: '{}'");
        assertThat(files.isChanged(directory)).isFalse();

        files.write(directory, files.read(directory).apis().getFirst(), ORDERS);
        assertThat(file("values/client.yaml")).doesNotExist();
        assertThat(file("environments/test.yaml")).exists();
    }

    @Test
    void keepsAnyTextOfABodyAsItIs() {
        final var texts = List.of("", " ", "\n", "null", "007", "~", "  indented\n\tand tabs \n\n", "a\rb\n", "# no comment", "😀 ș\n: -", "a\u0001b\nc", "---\n...\n",
            "\u00a0x\u2028y\nz", "{\"long\": \"" + "word ".repeat(400) + "\"}\n");
        for (final var text : texts) {
            files.write(directory, ORDERS, ORDERS.withValues(List.of(saved("odd", "Odd", text))));
            assertThat(new WorkspaceFiles().read(directory).apis().getFirst().values()).first()
                .extracting(values -> values.values().body()).as(text).isEqualTo(text);
        }
    }

    @Test
    void refusesValuesWhichCouldNotBeReadAgain() {
        final var large = ORDERS.withValues(List.of(saved("large", "Large", "x".repeat(2_000_001))));

        assertThatThrownBy(() -> files.write(directory, ORDERS, large)).isInstanceOf(ApiException.class).hasMessageContaining("2 MB");
        assertThat(file("values/large.yaml")).doesNotExist();
    }

    @Test
    void readsSavedValuesWrittenByHand() throws IOException {
        Files.createDirectories(file("values"));
        Files.writeString(file("values/b.yaml"), "endpoint: GET /orders\nparameters:\n  query:\n    from: 2026-01-10\n    page:\n");
        Files.writeString(file("values/a.yaml"), "name: No endpoint\n");
        Files.writeString(file("values/c.yml"), "endpoint: GET /orders\n");

        final var workspace = files.read(directory);

        assertThat(workspace.apis().getFirst().values()).containsExactly(
            new SavedValues("b", "b", "GET /orders", new RequestValues(Map.of("query", Map.of("from", "2026-01-10")), "", null)));
        assertThat(workspace.problems()).containsExactlyInAnyOrder("apis/orders/values/a.yaml: endpoint is missing, such as GET /orders",
            "apis/orders/values/c.yml: the name of the file must end with .yaml");
        assertThat(files.findValueIds(directory, "orders")).containsExactly("a", "b", "c");

        files.delete(directory, workspace.apis().getFirst());
        assertThat(file("values")).isDirectoryContaining("glob:**/c.yml").isDirectoryNotContaining("glob:**/{a,b}.yaml");
    }

    @Test
    void doesNotReachFilesOutsideTheWorkspace() throws IOException {
        for (final var source : List.of("../../secret.json", "C:\\\\Users\\\\x.json", "\\\\\\\\server\\\\share", "file:///etc/passwd")) {
            Files.writeString(file("api.yaml"), "source: \"" + source + "\"\n");
            assertThat(files.read(directory).problems()).hasSize(1);
        }
        assertThatThrownBy(() -> files.readDocument(directory, "orders", "../../workspace.yaml")).isInstanceOf(ApiException.class);
    }

    @Test
    void deletesOnlyWhatItKnows() throws IOException {
        files.writeDocument(directory, "orders", "openapi.json", "{}");
        Files.writeString(file("notes.txt"), "mine");
        final var api = new Api("orders", "Orders", "https://x/v3/api-docs", "openapi.json", ORDERS.environments());

        files.delete(directory, api);

        assertThat(directory.resolve("apis/orders")).isDirectoryContaining("glob:**notes.txt").isDirectoryNotContaining("glob:**.{yaml,json}");
        Files.delete(file("notes.txt"));
        assertThat(files.read(directory).apis()).isEmpty();
    }

    @Test
    void refusesAWorkspaceOfANewerVersion() throws IOException {
        Files.writeString(directory.resolve("workspace.yaml"), "version: 2\nname: X\n");
        assertThatThrownBy(() -> files.read(directory)).isInstanceOf(ApiException.class).hasMessageContaining("newer version");
        assertThatThrownBy(() -> files.read(directory.resolve("apis"))).isInstanceOf(ApiException.class).hasMessageContaining("not a workspace");
    }

    @Test
    void makesNamesOfFiles() {
        assertThat(FileNames.create("Comenzi și Plăți / v2", "api", List.of())).isEqualTo("comenzi-si-plati-v2");
        assertThat(FileNames.create("TEST", "api", List.of("Test", "test-2"))).isEqualTo("test-3");
        assertThat(FileNames.create("...", "api", List.of())).isEqualTo("api");
        assertThat(FileNames.create("CON", "api", List.of())).isEqualTo("con-2");
    }

    private static SavedValues saved(String id, String name, String body) {
        final var query = new LinkedHashMap<String, String>();
        query.put("on", "yes");
        query.put("code", "007");
        final var parameters = new LinkedHashMap<String, Map<String, String>>();
        parameters.put("path", Map.of("id", "{{customerId}}"));
        parameters.put("query", query);
        return new SavedValues(id, name, "POST /orders/{id}", new RequestValues(parameters, "X-Request-Id: 42", body));
    }

    private Path file(String name) {
        return directory.resolve("apis/orders").resolve(name);
    }

}
