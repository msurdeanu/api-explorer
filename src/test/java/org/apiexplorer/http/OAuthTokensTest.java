package org.apiexplorer.http;

import com.sun.net.httpserver.HttpServer;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.domain.OAuthLogin.Flow;
import org.apiexplorer.service.SettingService;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.SettingsFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Obtains tokens from a login server made for the test.
 */
class OAuthTokensTest {

    @TempDir
    private Path directory;
    private HttpServer server;
    private String address;
    private HttpExecutor executor;
    private String redirect;

    /** What the login server answers, in this order. */
    private final Deque<Answer> answers = new ArrayDeque<>();
    /** What it has received, with the header {@code Authorization} among the fields. */
    private final List<Map<String, String>> received = new ArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        address = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/", exchange -> {
            final var fields = parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (exchange.getRequestHeaders().containsKey("Authorization")) {
                fields.put("Authorization", exchange.getRequestHeaders().getFirst("Authorization"));
            }
            received.add(fields);
            final var answer = answers.removeFirst();
            final var body = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer.status(), body.length);
            try (exchange) {
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        executor = new HttpExecutor(new HttpClients(new SettingService(new SettingsFile(new DataDirectory(directory)))));
        try (var free = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            redirect = "http://localhost:" + free.getLocalPort() + "/callback";
        }
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void keepsTheTokenOfAClient() throws InterruptedException {
        answer(200, "{\"access_token\": \"one\", \"expires_in\": 3600}");
        final var tokens = tokens(_ -> { });
        final var login = login(Flow.CLIENT_CREDENTIALS, "/token");

        assertThat(tokens.find(login)).isEqualTo("one");
        assertThat(tokens.find(login)).isEqualTo("one");

        assertThat(received).containsExactly(Map.of("grant_type", "client_credentials", "scope", "read write",
            "Authorization", "Basic " + Base64.getEncoder().encodeToString("shop:s%3A1".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void obtainsAnotherOneAfterTheServerRefusedIt() throws InterruptedException {
        answer(200, "{\"access_token\": \"one\"}");
        answer(200, "{\"access_token\": \"two\"}");
        final var tokens = tokens(_ -> { });
        final var login = login(Flow.CLIENT_CREDENTIALS, "/token");

        assertThat(tokens.find(login)).isEqualTo("one");
        tokens.expire(login);

        assertThat(tokens.find(login)).isEqualTo("two");
    }

    @Test
    void sendsTheSecretAmongTheFieldsWhenTheHeaderIsRefused() throws InterruptedException {
        answer(401, "{\"error\": \"invalid_client\"}");
        answer(200, "{\"access_token\": \"one\"}");

        assertThat(tokens(_ -> { }).find(login(Flow.PASSWORD, "/token"))).isEqualTo("one");

        assertThat(received.getLast()).isEqualTo(Map.of("grant_type", "password", "username", "ana", "password", "p&w", "scope", "read write",
            "client_id", "shop", "client_secret", "s:1"));
    }

    @Test
    void renewsAnExpiredToken() throws InterruptedException {
        answer(200, "{\"access_token\": \"one\", \"refresh_token\": \"r1\", \"expires_in\": 0}");
        answer(200, "{\"access_token\": \"two\", \"expires_in\": \"0\"}");
        answer(400, "{\"error\": \"invalid_grant\"}");
        answer(200, "{\"access_token\": \"three\", \"expires_in\": 60}");
        final var tokens = tokens(_ -> { });
        final var login = login(Flow.PASSWORD, "/token");

        assertThat(List.of(tokens.find(login), tokens.find(login), tokens.find(login), tokens.find(login))).containsExactly("one", "two", "three", "three");

        assertThat(received).extracting(fields -> fields.get("grant_type")).containsExactly("password", "refresh_token", "refresh_token", "password");
        // The second answer had no other one, so the first stays good
        assertThat(received.get(2)).containsEntry("refresh_token", "r1");
    }

    @Test
    void logsInWithTheBrowser() throws Exception {
        answer(200, "{\"token_endpoint\": \"" + address + "/real-token\", \"authorization_endpoint\": \"" + address + "/login?tenant=1\"}");
        answer(200, "{\"access_token\": \"one\", \"refresh_token\": \"r1\", \"expires_in\": 3600}");
        final var opened = new CompletableFuture<Map<String, String>>();
        final var pages = new ArrayList<Integer>();
        final var tokens = tokens(page -> {
            assertThat(page.toString()).startsWith(address + "/login?tenant=1&");
            final var asked = parse(page.getRawQuery());
            opened.complete(asked);
            // A page which guesses the address must not be able to end the login
            pages.add(visit("?code=evil&state=guess"));
            pages.add(visit("?code=c%2F1&state=" + asked.get("state")));
        });
        final var login = login(Flow.BROWSER, OAuthLogin.DISCOVERY);

        assertThat(tokens.needsBrowser(login)).isTrue();
        assertThat(tokens.find(login)).isEqualTo("one");
        assertThat(tokens.needsBrowser(login)).isFalse();

        final var asked = opened.join();
        assertThat(pages).containsExactly(404, 200);
        assertThat(asked).containsEntry("client_id", "shop").containsEntry("redirect_uri", redirect).containsEntry("scope", "read write")
            .containsEntry("response_type", "code").containsEntry("code_challenge_method", "S256");
        final var exchanged = received.getLast();
        assertThat(exchanged).containsEntry("grant_type", "authorization_code").containsEntry("code", "c/1").containsEntry("redirect_uri", redirect);
        final var digest = MessageDigest.getInstance("SHA-256").digest(exchanged.get("code_verifier").getBytes(StandardCharsets.US_ASCII));
        assertThat(asked.get("code_challenge")).isEqualTo(Base64.getUrlEncoder().withoutPadding().encodeToString(digest));
    }

    @Test
    void tellsWhyThereIsNoToken() {
        answer(400, "{\"error\": \"invalid_scope\", \"error_description\": \"No such scope\"}");
        final var refused = tokens(page -> visit("?error=access_denied&error_description=Not+today&state=" + parse(page.getRawQuery()).get("state")));

        assertThatThrownBy(() -> refused.find(login(Flow.CLIENT_CREDENTIALS, "/token"))).isInstanceOf(ApiException.class)
            .hasMessageContaining("400 Bad Request, invalid_scope — No such scope");
        assertThatThrownBy(() -> refused.find(browserLogin(redirect))).isInstanceOf(ApiException.class).hasMessageContaining("access_denied — Not today");
        assertThatThrownBy(() -> refused.find(browserLogin("https://evil.test/callback"))).isInstanceOf(ApiException.class)
            .hasMessageContaining("redirect address");
    }

    @Test
    void stopsWaitingWhenItIsCancelled() throws InterruptedException {
        final var opened = new CountDownLatch(2);
        final var tokens = tokens(_ -> opened.countDown());
        final var failure = new CompletableFuture<Exception>();
        final Runnable find = () -> {
            try {
                tokens.find(browserLogin(redirect));
            } catch (InterruptedException exception) {
                failure.complete(exception);
            }
        };

        for (int i = 0; i < 2; i++) {
            // The second one needs the port again
            final var thread = Thread.ofVirtual().start(find);
            while (opened.getCount() > 1 - i) {
                Thread.sleep(5);
            }
            thread.interrupt();
            assertThat(thread.join(java.time.Duration.ofSeconds(5))).isTrue();
        }

        assertThat(failure.join()).isInstanceOf(InterruptedException.class);
    }

    @Test
    void fillsInTheVariablesButNotTheAddresses() {
        final var environment = new Environment("test", "TEST", "", Map.of("x", "7"), List.of(), false);
        final var login = new OAuthLogin(Flow.PASSWORD, "https://{{x}}/token", "", "", "{{x}}", "{{x}}", "u{{x}}", "p{{x}}", "s{{x}}");

        final var filled = Variables.fill(login, environment);

        assertThat(filled).isEqualTo(new OAuthLogin(Flow.PASSWORD, "https://{{x}}/token", "", "", "7", "7", "u7", "p7", "s7"));
        assertThat(filled.toString()).doesNotContain("p7");
    }

    private OAuthTokens tokens(Consumer<URI> browser) {
        // A browser does not wait for the application
        return new OAuthTokens(executor, new BrowserLogin(browser));
    }

    private OAuthLogin login(Flow flow, String path) {
        final UnaryOperator<String> forBrowser = text -> flow == Flow.BROWSER ? text : "";
        return new OAuthLogin(flow, address + path, "", forBrowser.apply(redirect), "shop", "s:1", flow == Flow.PASSWORD ? "ana" : "",
            flow == Flow.PASSWORD ? "p&w" : "", "read write");
    }

    private OAuthLogin browserLogin(String redirectUrl) {
        return new OAuthLogin(Flow.BROWSER, address + "/token", address + "/login", redirectUrl, "shop", "", "", "", "");
    }

    private int visit(String query) {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create(redirect + query)).build(), HttpResponse.BodyHandlers.ofString()).statusCode();
        } catch (IOException | InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void answer(int status, String body) {
        answers.add(new Answer(status, body));
    }

    private static Map<String, String> parse(String query) {
        return Arrays.stream(query.split("&")).filter(pair -> pair.contains("="))
            .collect(Collectors.toMap(pair -> pair.substring(0, pair.indexOf('=')),
                pair -> URLDecoder.decode(pair.substring(pair.indexOf('=') + 1), StandardCharsets.UTF_8)));
    }

    private record Answer(int status, String body) {
    }

}
