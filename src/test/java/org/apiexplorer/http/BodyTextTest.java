package org.apiexplorer.http;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BodyTextTest {

    @Test
    void keepsTheVariablesWithAndWithoutQuotes() {
        final var text = "{\"id\": {{ id }}, \"name\": \"a \\\"{{name}}\\\" \\\\\", \"list\": [{{a}},{{b}}], \"inner\": {\"x\":{{x}}}}";

        final var value = BodyText.parse(text).orElseThrow();

        assertThat(BodyText.isMarked(value.path("id"))).isTrue();
        assertThat(value.path("name").asString()).isEqualTo("a \"{{name}}\" \\");
        assertThat(BodyText.write(value).replaceAll("\\s+(?=[^\"]*(\"[^\"]*\"[^\"]*)*$)", ""))
            .contains("{{id}}").contains("[{{a}},{{b}}]").contains("{\"x\":{{x}}}").contains("a \\\"{{name}}\\\" \\\\");
        assertThat(BodyText.parse(BodyText.write(value))).contains(value);
    }

    @Test
    void tellsWhatIsWrong() {
        assertThat(BodyText.findError("{\"id\": {{id}}}")).isEmpty();
        assertThat(BodyText.findError("{\"id\": {{id}}")).isPresent();
        assertThat(BodyText.parse("\"unfinished \\")).isEmpty();
        assertThat(BodyText.parse(" ")).isEmpty();
    }

}
