package org.apiexplorer.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.openapi.DocumentLoader;
import org.apiexplorer.openapi.OpenApiParser;
import org.apiexplorer.openapi.Operation;
import org.apiexplorer.openapi.Parameter;
import org.apiexplorer.openapi.Place;
import org.apiexplorer.openapi.SecurityScheme;
import org.apiexplorer.openapi.ValueKind;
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
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Sends requests to a real server, which answers with what it has received.
 */
class HttpExecutorTest {

    private static final Parameter ID = parameter("id", Place.PATH, ValueKind.SINGLE, "");
    private static final Parameter TAGS = parameter("tags", Place.QUERY, ValueKind.LIST, "");
    private static final Parameter IDS = parameter("ids", Place.QUERY, ValueKind.LIST, ",");
    private static final Parameter TRACE = parameter("X-Trace", Place.HEADER, ValueKind.SINGLE, ",");

    @TempDir
    private Path directory;
    private HttpServer server;
    private String address;
    private HttpClients clients;
    private HttpExecutor executor;
    private Map<String, String> received;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
        address = "http://localhost:" + server.getAddress().getPort();
        clients = new HttpClients(new SettingService(new SettingsFile(new DataDirectory(directory))));
        executor = new HttpExecutor(clients);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsParametersAndCredentials() throws InterruptedException {
        answer("/", 200, "application/json", "{\"price\": 1.10}");
        final var values = new LinkedHashMap<Parameter, List<String>>();
        values.put(ID, List.of("a b/ă"));
        values.put(TAGS, List.of("x&y", "z"));
        values.put(IDS, List.of("1", "2"));
        values.put(TRACE, List.of("t"));
        final var schemes = List.of(new SecurityScheme("login", SecurityScheme.Kind.BASIC, Place.HEADER, "", ""),
            new SecurityScheme("key", SecurityScheme.Kind.API_KEY, Place.QUERY, "api_key", ""),
            new SecurityScheme("other", SecurityScheme.Kind.API_KEY, Place.HEADER, "X-Other", ""));
        final var input = new RequestInput(address + "/api/", values, new RequestBody.Text("application/json", "{\"a\":\"ș\"}"),
            List.of(new Header("accept", "text/plain")), Map.of("login", "me:secret", "key", "k", "other", "not asked for"));

        final var response = executor.send(RequestBuilder.build(operation(), schemes, input));

        assertThat(received).containsEntry("line", "POST /api/items/a%20b%2F%C4%83?tags=x%26y&tags=z&ids=1,2&api_key=k")
            .containsEntry("Accept", "text/plain")
            .containsEntry("X-trace", "t")
            .containsEntry("Authorization", "Basic bWU6c2VjcmV0")
            .containsEntry("Content-type", "application/json")
            .containsEntry("body", "{\"a\":\"ș\"}")
            .doesNotContainKey("X-other");
        assertThat(response.statusText()).isEqualTo("200 OK");
        assertThat(response.json()).hasToString("{\"price\":1.10}");
    }

    @Test
    void sendsAHeaderOnlyOnce() {
        final var accept = parameter("accept", Place.HEADER, ValueKind.SINGLE, "");
        final var authorization = parameter("Authorization", Place.HEADER, ValueKind.SINGLE, "");
        final var schemes = List.of(new SecurityScheme("login", SecurityScheme.Kind.BASIC, Place.HEADER, "", ""),
            new SecurityScheme("key", SecurityScheme.Kind.BEARER, Place.HEADER, "", ""));
        final var credentials = Map.of("login", "me:secret", "key", "abc");

        final var both = new RequestInput(address, Map.of(ID, List.of("1"), accept, List.of("text/csv")), new RequestBody.None(), List.of(), credentials);
        assertThat(RequestBuilder.build(operation(), schemes, both).headers())
            .containsExactly(new Header("accept", "text/csv"), new Header("Authorization", "Basic bWU6c2VjcmV0"));

        final var own = new RequestInput(address, Map.of(ID, List.of("1"), authorization, List.of("mine")), new RequestBody.None(), List.of(), credentials);
        assertThat(RequestBuilder.build(operation(), schemes, own).headers()).containsExactly(new Header("Accept", "*/*"), new Header("Authorization", "mine"));
    }

    @Test
    void doesNotShowADocumentAsText() throws InterruptedException {
        answer("/one", 200, "application/pdf", "%PDF-1.4\n%âãÏÓ\n");
        // A mistake, sent by a server which usually sends a document there
        answer("/two", 500, "application/pdf", "{\"error\": 1}");

        assertThat(executor.send(request("/one"))).returns("", ApiResponse::text).returns(null, ApiResponse::json);
        assertThat(executor.send(request("/two")).json()).hasToString("{\"error\":1}");
    }

    @Test
    void sendsToSeveralServersAtOnce() throws InterruptedException {
        answer("/one/items/1", 200, "application/json", "{\"a\": 1}");
        answer("/two/items/1", 200, "text/plain", "x\ny");
        final var requests = List.of(request("/one"), request("/two"));

        final var responses = executor.sendAll(requests);

        assertThat(responses.getFirst().comparableBody()).hasToString("{\"a\":1}");
        assertThat(responses.getLast().comparableBody()).hasToString("[\"x\",\"y\"]");
        final var closed = RequestBuilder.build(operation(), List.of(),
            new RequestInput("http://localhost:1", Map.of(ID, List.of("1")), new RequestBody.None(), List.of(), Map.of()));
        assertThatThrownBy(() -> executor.sendAll(List.of(requests.getFirst(), closed))).isInstanceOf(ApiException.class).hasMessageContaining("localhost:1");
    }

    @Test
    void sendsAFormWithAFile() throws IOException, InterruptedException {
        answer("/", 404, "text/plain", "no");
        final var file = Files.writeString(directory.resolve("note.txt"), "hello");
        final var form = new RequestBody.Form("multipart/form-data", List.of(
            new RequestBody.Field("title", "T", null, ""), new RequestBody.Field("file", "", file, "")));

        final var response = executor.send(RequestBuilder.build(operation(), List.of(),
            new RequestInput(address, Map.of(ID, List.of("1")), form, List.of(), Map.of())));

        final var boundary = received.get("Content-type").replace("multipart/form-data; boundary=", "");
        assertThat(received.get("body")).isEqualTo("--" + boundary + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\nT\r\n--" + boundary
            + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"note.txt\"\r\nContent-Type: text/plain\r\n\r\nhello\r\n--" + boundary + "--\r\n");
        assertThat(response).returns(404, ApiResponse::status).returns(null, ApiResponse::json).returns("no", ApiResponse::text);
    }

    @Test
    void explainsWhatIsWrong() {
        final var input = new RequestInput(address, Map.of(), new RequestBody.None(), List.of(), Map.of());
        assertThatThrownBy(() -> RequestBuilder.build(operation(), List.of(), input)).isInstanceOf(ApiException.class).hasMessageContaining("id");

        server.stop(0);
        final var request = RequestBuilder.build(operation(), List.of(),
            new RequestInput(address, Map.of(ID, List.of("1")), new RequestBody.None(), List.of(), Map.of()));
        assertThatThrownBy(() -> executor.send(request)).isInstanceOf(ApiException.class).hasMessageContaining("Is the server started?");
    }

    @Test
    void findsTheDocumentOfASwaggerPage() throws InterruptedException {
        answer("/shop/swagger-ui/index.html", 200, "text/html", "<!DOCTYPE html><html></html>");
        answer("/shop/v3/api-docs", 200, "application/json", "{\"openapi\":\"3.0.0\",\"paths\":{},\"servers\":[{\"url\":\"/shop\"}]}");
        final var loader = new DocumentLoader(clients, new OpenApiParser());

        final var document = loader.load(address + "/shop/swagger-ui/index.html").document();

        assertThat(document.source()).isEqualTo(address + "/shop/v3/api-docs");
        assertThat(document.servers()).containsExactly(address + "/shop");
        assertThatThrownBy(() -> loader.load(address + "/nothing")).isInstanceOf(ApiException.class).hasMessageContaining("404");
        // Java does not take such a name
        assertThatThrownBy(() -> loader.load("http://my_server:8080/v3/api-docs")).isInstanceOf(ApiException.class).hasMessageContaining("my_server");
    }

    @Test
    void findsTheDocumentAtTheRootOfTheServer() throws InterruptedException {
        answer("/ui/swagger-ui/", 200, "text/html", "<!DOCTYPE html><html></html>");
        answer("/v3/api-docs", 200, "application/yaml", "openapi: 3.0.0\npaths: {}\n");
        answer("/", 404, "text/plain", "no");

        final var document = new DocumentLoader(clients, new OpenApiParser()).load(address + "/ui/swagger-ui/").document();

        assertThat(document.source()).isEqualTo(address + "/v3/api-docs");
    }

    @Test
    void writesACurlCommand() {
        final var request = RequestBuilder.build(operation(), List.of(), new RequestInput("http://a.test", Map.of(ID, List.of("1")),
            new RequestBody.Text("application/json", "{\"a\":\"it's\"}"), List.of(), Map.of()));

        assertThat(CurlFormatter.format(request)).isEqualTo("""
            curl -X POST 'http://a.test/items/1' \\
              -H 'Accept: */*' \\
              -H 'Content-Type: application/json' \\
              --data-raw '{"a":"it'\\''s"}'""");
    }

    @Test
    void writesACurlCommandWithoutABody() {
        final var uri = URI.create("http://a.test/");

        // With -X, curl would wait for the body which the header announces
        assertThat(CurlFormatter.format(new ApiRequest("HEAD", uri, List.of(), new RequestBody.None()))).isEqualTo("curl --head 'http://a.test/'");
    }

    @Test
    void writesACurlCommandWithAForm() {
        final var form = new RequestBody.Form("multipart/form-data", List.of(new RequestBody.Field("title", "@a;b", null, ""),
            new RequestBody.Field("data", "{\"a\": \"x;y\\n\"}", null, "application/json"), new RequestBody.Field("file", "", Path.of("a;b, c.txt"), "")));

        assertThat(CurlFormatter.format(new ApiRequest("POST", URI.create("http://a.test/"), List.of(), form))).isEqualTo("""
            curl -X POST 'http://a.test/' \\
              --form-string 'title=@a;b' \\
              -F 'data="{\\"a\\": \\"x;y\\\\n\\"}";type=application/json' \\
              -F 'file=@"a;b, c.txt"'""");
    }

    private ApiRequest request(String root) {
        return RequestBuilder.build(operation(), List.of(),
            new RequestInput(address + root, Map.of(ID, List.of("1")), new RequestBody.None(), List.of(), Map.of()));
    }

    private void answer(String path, int status, String type, String body) {
        server.createContext(path, exchange -> {
            received = read(exchange);
            exchange.getResponseHeaders().add("Content-Type", type);
            final var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    private static Map<String, String> read(HttpExchange exchange) throws IOException {
        final var request = new LinkedHashMap<String, String>();
        request.put("line", exchange.getRequestMethod() + " " + exchange.getRequestURI());
        exchange.getRequestHeaders().forEach((name, values) -> request.put(name, String.join("; ", values)));
        request.put("body", new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        return request;
    }

    private static Operation operation() {
        return new Operation("POST", "/items/{id}", "", "items", "", "", false, List.of(ID, TAGS, IDS, TRACE), null, "*/*",
            Set.of("login", "key"));
    }

    private static Parameter parameter(String name, Place place, ValueKind kind, String separator) {
        return new Parameter(name, place, kind, "string", false, "", List.of(), "", separator);
    }

}
