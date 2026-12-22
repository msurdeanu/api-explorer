package org.apiexplorer.openapi;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.json.Json;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenApiParserTest {

    private final OpenApiParser parser = new OpenApiParser();

    @Test
    void readsTheServers() throws IOException {
        assertThat(read("openapi3.yaml").servers()).containsExactly("http://localhost:9000/api", "https://eu.shop.test/api");
        assertThat(read("swagger2.json").servers()).containsExactly("https://old.shop.test/v1", "http://old.shop.test/v1");
        assertThat(parser.parse("x", "{\"openapi\":\"3.0.0\",\"paths\":{}}", null).servers()).containsExactly("http://localhost:8080");
        assertThat(parser.parse("x", "{\"swagger\":\"2.0\",\"basePath\":\"/v2\",\"paths\":{}}", URI.create("https://a.test/docs/x.json")).servers())
            .containsExactly("https://a.test/v2");
    }

    @Test
    void readsParametersOfThePathAndOfTheEndpoint() throws IOException {
        final var operation = find(read("openapi3.yaml"), "GET", "/customers/{id}");

        assertThat(operation.parameters()).extracting(Parameter::name).containsExactly("id", "X-Trace");
        assertThat(operation.parameters().getFirst()).returns("7", Parameter::example).returns("integer (int64)", Parameter::type);
        assertThat(operation.parameters().getLast()).returns(true, Parameter::required).returns("abc", Parameter::example);
        assertThat(operation.accept()).isEqualTo("application/json");
        assertThat(operation.security()).containsExactly("token");
        assertThat(find(read("openapi3.yaml"), "DELETE", "/customers/{id}").security()).isEmpty();
    }

    @Test
    void splitsAnObjectInTheQuery() throws IOException {
        final var parameters = find(read("openapi3.yaml"), "GET", "/customers").parameters();

        assertThat(parameters).extracting(Parameter::name).containsExactly("page", "sort", "status", "ids");
        assertThat(parameters).extracting(Parameter::separator).containsExactly("", "", "", ",");
        assertThat(parameters.get(2)).returns(List.of("NEW", "OLD"), Parameter::options).returns(ValueKind.LIST, Parameter::kind);
    }

    @Test
    void makesUpABodyWithoutGoingRoundInCircles() throws IOException {
        final var document = read("openapi3.yaml");
        final var body = find(document, "POST", "/customers").body();

        assertThat(SchemaSampler.sample(document.schemas(), body.schema())).isEqualTo(Json.parse("""
            {"name": "string", "born": "2026-01-31", "address": {"city": "Cluj"}, "friends": [], "scores": {"key": 0}}
            """).orElseThrow());
    }

    @Test
    void readsAForm() throws IOException {
        final var body = find(read("openapi3.yaml"), "POST", "/photos").body();

        assertThat(body.fields()).extracting(Parameter::kind).containsExactly(ValueKind.FILE, ValueKind.SINGLE, ValueKind.JSON);
        assertThat(body.fields()).extracting(Parameter::required).containsExactly(true, false, false);
    }

    @Test
    void readsSwagger2() throws IOException {
        final var document = read("swagger2.json");
        final var post = find(document, "POST", "/orders");

        assertThat(post.body().contentType()).isEqualTo("application/json");
        assertThat(SchemaSampler.sample(document.schemas(), post.body().schema())).hasToString("{\"total\":9.5}");
        assertThat(document.schemas().describe(post.body().schema())).isEqualTo("Order");
        assertThat(find(document, "GET", "/orders").parameters()).extracting(Parameter::separator).containsExactly("", ",");
        assertThat(find(document, "POST", "/files").body()).returns("multipart/form-data", BodyContent::contentType)
            .extracting(body -> body.fields().getFirst().kind()).isEqualTo(ValueKind.FILE);
        assertThat(document.securitySchemes()).containsExactly(new SecurityScheme("login", SecurityScheme.Kind.BASIC, Place.HEADER, "", ""));
    }

    @Test
    void readsHowToObtainAToken() {
        final var version3 = """
            {"openapi": "3.0.0", "paths": {}, "components": {"securitySchemes": {
              "sso": {"type": "oauth2", "flows": {
                "authorizationCode": {"authorizationUrl": "/login", "tokenUrl": "https://sso.test/token", "scopes": {"read": "", "write": ""}},
                "clientCredentials": {"tokenUrl": "token", "scopes": {}}}},
              "oidc": {"type": "openIdConnect", "openIdConnectUrl": "https://sso.test/.well-known/openid-configuration"}}}}""";
        final var version2 = """
            {"swagger": "2.0", "paths": {}, "securityDefinitions": {
              "sso": {"type": "oauth2", "flow": "application", "tokenUrl": "https://sso.test/token", "scopes": {"read": ""}}}}""";

        final var schemes = parser.parse("x", version3, URI.create("https://a.test/docs/x.json")).securitySchemes();

        assertThat(schemes.getFirst().logins()).containsExactlyInAnyOrder(
            login(OAuthLogin.Flow.BROWSER, "https://sso.test/token", "https://a.test/login", "read write"),
            login(OAuthLogin.Flow.CLIENT_CREDENTIALS, "https://a.test/docs/token", "", ""));
        assertThat(schemes.getLast().logins()).extracting(OAuthLogin::tokenUrl).containsOnly("https://sso.test/.well-known/openid-configuration");
        assertThat(parser.parse("x", version2, null).securitySchemes().getFirst().logins())
            .containsExactly(login(OAuthLogin.Flow.CLIENT_CREDENTIALS, "https://sso.test/token", "", "read"));
    }

    private static OAuthLogin login(OAuthLogin.Flow flow, String tokenUrl, String authorizationUrl, String scopes) {
        return new OAuthLogin(flow, tokenUrl, authorizationUrl, "", "", "", "", "", scopes);
    }

    @Test
    void searchesByAllTheWords() throws IOException {
        final var operation = find(read("openapi3.yaml"), "GET", "/customers/{id}");

        assertThat(operation.matches("get CUST")).isTrue();
        assertThat(operation.matches("one customer")).isTrue();
        assertThat(operation.matches("post cust")).isFalse();
    }

    @Test
    void refusesOtherFiles() {
        assertThatThrownBy(() -> parser.parse("x", "{\"name\": \"x\"}", null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> parser.parse("x", "{\"name\": ", null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> parser.parse("x", "a: [", null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> parser.parse("x", "", null)).isInstanceOf(ApiException.class);
    }

    private ApiDocument read(String name) throws IOException {
        try (var file = getClass().getResourceAsStream("/documents/" + name)) {
            return parser.parse(name, new String(file.readAllBytes(), StandardCharsets.UTF_8), URI.create("http://localhost:9000/v3/api-docs"));
        }
    }

    private static Operation find(ApiDocument document, String method, String path) {
        return document.operations().stream().filter(found -> found.method().equals(method) && found.path().equals(path)).findFirst().orElseThrow();
    }

}
