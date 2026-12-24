package org.apiexplorer.view;

import com.sun.net.httpserver.HttpServer;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.EnvironmentList;
import org.apiexplorer.domain.RequestValues;
import org.apiexplorer.domain.SavedValues;
import org.apiexplorer.http.HttpClients;
import org.apiexplorer.openapi.DocumentLoader;
import org.apiexplorer.openapi.OpenApiParser;
import org.apiexplorer.service.ApiService;
import org.apiexplorer.service.FirstWorkspace;
import org.apiexplorer.service.SecretService;
import org.apiexplorer.service.SettingService;
import org.apiexplorer.service.WorkspaceService;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.EnvironmentFile;
import org.apiexplorer.storage.OldSettingsFile;
import org.apiexplorer.storage.SecretCipher;
import org.apiexplorer.storage.SecretsFile;
import org.apiexplorer.storage.SettingsFile;
import org.apiexplorer.storage.WorkspaceArchive;
import org.apiexplorer.storage.WorkspaceFiles;
import org.apiexplorer.storage.WorkspaceListFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the user changes while a slow server sends a document must not be lost.
 */
class WorkspaceBarTest {

    private static final Environment CORRECTED = new Environment("local", "Local", "https://corrected.test", Map.of("id", "7"), List.of(), false);
    private static final Environment ADDED = new Environment("added", "Added", "https://added.test", Map.of(), List.of(), false);

    private static final SavedValues SAVED = new SavedValues("", "Test client", "GET /orders", new RequestValues(Map.of("query", Map.of("id", "7")), "", null));

    @TempDir
    private Path directory;
    private HttpServer server;
    private String address;
    /** Opened when the server may answer. */
    private volatile CountDownLatch gate = new CountDownLatch(0);
    private CountDownLatch asked = new CountDownLatch(1);
    private Path workspace;
    private WorkspaceBar bar;
    private final AtomicReference<ApiSession> shown = new AtomicReference<>();

    @BeforeAll
    static void startJavaFx() {
        JavaFx.start();
    }

    @BeforeEach
    void openAnApi() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        address = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/", exchange -> {
            asked.countDown();
            try {
                gate.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            final var body = "{\"openapi\": \"3.0.0\", \"info\": {\"title\": \"Shop\"}, \"paths\": {}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        final var data = new DataDirectory(directory.resolve("data"));
        final var files = new WorkspaceFiles();
        final var loader = new DocumentLoader(new HttpClients(new SettingService(new SettingsFile(data))), new OpenApiParser());
        final var secretService = new SecretService(new SecretsFile(data, new SecretCipher()));
        final var first = new FirstWorkspace(files, new EnvironmentFile(data), new OldSettingsFile(data), loader);
        final var service = new WorkspaceService(files, new WorkspaceListFile(data), new WorkspaceArchive(files), first, secretService, data);
        workspace = data.resolve("workspaces").resolve("personal");
        bar = JavaFx.call(() -> new WorkspaceBar(service, new ApiService(loader, files, secretService), secretService));
        JavaFx.run(() -> {
            bar.setOnOpened(shown::set);
            bar.start(true);
        });
        JavaFx.waitFor(() -> !apiMenu().getParent().getChildrenUnmodifiable().get(1).isDisabled());
        JavaFx.run(() -> bar.add(address + "/v3/api-docs", ""));
        JavaFx.waitFor(() -> shown.get() != null);
        gate = new CountDownLatch(1);
        asked = new CountDownLatch(1);
    }

    @AfterEach
    void stop() {
        gate.countDown();
        server.stop(0);
    }

    @Test
    void keepsWhatIsChangedWhileACopyIsMade() throws Exception {
        choose("Keep a copy of the document");

        changeAndAnswer();
        JavaFx.waitFor(() -> workspace.resolve("apis/shop/openapi.json").toFile().exists());

        assertThat(read()).returns("openapi.json", Api::copy).returns(List.of(CORRECTED, ADDED), Api::environments)
            .returns(List.of(SAVED.withId("test-client-get-orders")), Api::values);
    }

    @Test
    void keepsWhatIsChangedWhileTheDocumentIsReadAgain() throws Exception {
        final var before = shown.get();
        choose("Reload the document");

        changeAndAnswer();
        JavaFx.waitFor(() -> shown.get() != before);

        assertThat(shown.get().environments().get().environments()).containsExactly(CORRECTED, ADDED);
        assertThat(read().environments()).containsExactly(CORRECTED, ADDED);
        assertThat(shown.get().values().get()).isEqualTo(read().values()).hasSize(1);
    }

    @Test
    void keepsWhatIsChangedWhileAnotherApiIsAdded() throws Exception {
        final var before = shown.get();
        JavaFx.run(() -> bar.add(address + "/other", "Other"));

        changeAndAnswer();
        JavaFx.waitFor(() -> shown.get() != before);
        final var other = shown.getAndSet(null);
        JavaFx.run(() -> bar.reload());
        JavaFx.waitFor(() -> shown.get() != null);

        assertThat(other.apiId()).isEqualTo("other");
        assertThat(before.environments().get().environments()).containsExactly(CORRECTED, ADDED);
        assertThat(before.values().get()).extracting(SavedValues::name).containsExactly("Test client");
    }

    @Test
    void doesNotReplaceTheSavedValuesOfSomebodyElse() throws Exception {
        final var session = shown.get();
        assertThat(JavaFx.call(() -> bar.saveValues(session, SAVED))).isTrue();
        final var mine = session.values().get().getFirst();
        final var file = workspace.resolve("apis/shop/values/test-client-get-orders.yaml");
        final var theirs = Files.readString(file).replace("Test client", "Theirs");
        Files.writeString(file, theirs);

        assertThat(JavaFx.call(() -> bar.saveValues(session, mine.withName("Mine")))).isFalse();
        assertThat(JavaFx.call(() -> bar.deleteValues(session, mine))).isFalse();
        assertThat(file).hasContent(theirs);
        assertThat(session.values().get()).containsExactly(mine);

        JavaFx.run(() -> bar.reload());
        JavaFx.waitFor(() -> "Theirs".equals(session.values().get().getFirst().name()));
        assertThat(JavaFx.call(() -> bar.deleteValues(session, session.values().get().getFirst()))).isTrue();
        assertThat(file).doesNotExist();
        assertThat(session.values().get()).isEmpty();
    }

    /**
     * Corrects an environment, adds another one and saves values before the server answers.
     */
    private void changeAndAnswer() throws Exception {
        assertThat(asked.await(20, TimeUnit.SECONDS)).isTrue();
        final var session = shown.get();
        JavaFx.run(() -> bar.save(session, new EnvironmentsDialog.Changed(new EnvironmentList("local", List.of(CORRECTED, ADDED)), Map.of())));
        assertThat(JavaFx.call(() -> bar.saveValues(session, SAVED))).isTrue();
        gate.countDown();
    }

    private void choose(String text) throws Exception {
        JavaFx.run(() -> apiMenu().getItems().stream().filter(item -> text.equals(item.getText())).findFirst().ifPresent(MenuItem::fire));
    }

    private MenuButton apiMenu() {
        return (MenuButton) ((HBox) bar.getChildren().get(1)).getChildren().getLast();
    }

    private Api read() {
        return new WorkspaceFiles().read(workspace).apis().getFirst();
    }

}
