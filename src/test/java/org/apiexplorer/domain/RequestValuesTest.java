package org.apiexplorer.domain;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RequestValuesTest {

    @Test
    void leavesOutWhatIsEmpty() {
        final var values = new RequestValues(Map.of("query", Map.of("status", "PAID", "page", ""), "path", Map.of("id", "")), "", null);

        assertThat(values.parameters()).isEqualTo(Map.of("query", Map.of("status", "PAID")));
        assertThat(values).isEqualTo(new RequestValues(Map.of("query", Map.of("status", "PAID")), "", null));
    }

    @Test
    void doesNotDependOnTheLineEndsOfTheSystem() {
        assertThat(new RequestValues(Map.of(), "", "{\r\n}")).isEqualTo(new RequestValues(Map.of(), "", "{\n}"));
    }

    @Test
    void findsWhatLooksSecret() {
        final var values = new RequestValues(Map.of("header", Map.of("X-Api-Key", "abc", "X-Request-Id", "42")),
            "Authorization: Bearer abc\nAccept: text/plain\nnot a header", "{\"user\": \"ana\", \"passWord\" : \"x\", \"token\": \"\", \"age\": 7}");

        assertThat(values.findSecrets()).containsExactly("X-Api-Key", "Authorization", "passWord");
    }

    @Test
    void acceptsAVariableInPlaceOfASecret() {
        final var values = new RequestValues(Map.of("query", Map.of("token", "{{token}}")), "Authorization: Bearer {{token}}", "{\"password\": \"{{password}}\"}");

        assertThat(values.findSecrets()).isEmpty();
    }

}
