package org.apiexplorer.http;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.openapi.Parameter;
import org.apiexplorer.openapi.Place;
import org.apiexplorer.openapi.ValueKind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VariablesTest {

    private static final Parameter ID = new Parameter("id", Place.PATH, ValueKind.SINGLE, "string", true, "", List.of(), "", "");
    private static final Environment TEST = new Environment("1", "TEST", "", Map.of("id", "7", "host", "a.test", "token", "$1\\x"), List.of("password"), false);

    @Test
    void fillsTheWholeRequest() {
        final var filled = Variables.fill(new RequestInput("https://{{host}}/api", Map.of(ID, List.of("c-{{ id }}")),
            new RequestBody.Text("application/json", "{\"id\": {{id}}}"), List.of(new Header("X-Token", "{{token}}")), Map.of("key", "{{token}}")), TEST);

        assertThat(filled).isEqualTo(new RequestInput("https://a.test/api", Map.of(ID, List.of("c-7")),
            new RequestBody.Text("application/json", "{\"id\": 7}"), List.of(new Header("X-Token", "$1\\x")), Map.of("key", "$1\\x")));
    }

    @Test
    void keepsTheBodyValidJson() {
        final var values = new Environment("1", "TEST", "", Map.of("password", "pa\"ss\\1\n", "ids", "[1, \"a\"]"), List.of(), false);
        final var text = "{\"a \\\"{{password}}\": \"x {{password}}\", \"ids\": {{ids}}, \"b\": \"{{ids}}\"}";

        assertThat(fillBody("application/json; charset=utf-8", text, values))
            .isEqualTo("{\"a \\\"pa\\\"ss\\\\1\\n\": \"x pa\\\"ss\\\\1\\n\", \"ids\": [1, \"a\"], \"b\": \"[1, \\\"a\\\"]\"}");
        // Another kind of text has no such rules
        assertThat(fillBody("text/plain", "\"{{password}}\"", values)).isEqualTo("\"pa\"ss\\1\n\"");
        assertThatThrownBy(() -> fillBody("application/json", "{\"a\": \"{{x}}\", \"b\": {{y}}}", values)).hasMessageEndingWith(": x, y");

        final var form = new RequestBody.Form("multipart/form-data", List.of(new RequestBody.Field("data", "[\"{{password}}\"]", null, "application/json")));
        assertThat(Variables.fill(new RequestInput("", Map.of(), form, List.of(), Map.of()), values).body())
            .isEqualTo(new RequestBody.Form("multipart/form-data", List.of(new RequestBody.Field("data", "[\"pa\\\"ss\\\\1\\n\"]", null, "application/json"))));
    }

    private static String fillBody(String type, String text, Environment environment) {
        final var input = new RequestInput("", Map.of(), new RequestBody.Text(type, text), List.of(), Map.of());
        return ((RequestBody.Text) Variables.fill(input, environment).body()).text();
    }

    @Test
    void fillsForms() {
        final var form = new RequestBody.Form("multipart/form-data", List.of(new RequestBody.Field("title", "{{id}}", null, "")));

        assertThat(Variables.fill(new RequestInput("", Map.of(), form, List.of(), Map.of()), TEST).body())
            .isEqualTo(new RequestBody.Form("multipart/form-data", List.of(new RequestBody.Field("title", "7", null, ""))));
    }

    @Test
    void tellsWhichVariableIsMissing() {
        final var input = new RequestInput("{{host}}/{{other}}", Map.of(), new RequestBody.None(), List.of(), Map.of());

        assertThatThrownBy(() -> Variables.fill(input, TEST)).isInstanceOf(ApiException.class).hasMessageContaining("TEST").hasMessageEndingWith(": other");
    }

}
