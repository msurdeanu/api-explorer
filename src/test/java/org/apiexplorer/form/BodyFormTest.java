package org.apiexplorer.form;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.http.BodyText;
import org.apiexplorer.json.Json;
import org.apiexplorer.openapi.Schemas;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BodyFormTest {

    private static final JsonNode DOCUMENT = json("""
        {"Customer": {"type": "object", "required": ["name", "address"], "properties": {
          "id": {"type": "integer", "readOnly": true},
          "name": {"type": "string"},
          "age": {"type": ["integer", "null"]},
          "score": {"type": "number"},
          "vip": {"type": "boolean"},
          "status": {"type": "string", "enum": ["NEW", "OLD"]},
          "address": {"type": "object", "required": ["city"], "properties": {"city": {"type": "string"}, "zip": {"type": "string"}}},
          "tags": {"type": "array", "items": {"type": "string"}},
          "orders": {"type": "array", "items": {"type": "object", "required": ["sku"], "properties": {"sku": {"type": "string"}, "qty": {"type": "integer"}}}},
          "scores": {"type": "object", "additionalProperties": {"type": "number"}},
          "anything": {},
          "parent": {"$ref": "#/Customer"}}}}""");
    private static final Schemas SCHEMAS = new Schemas(DOCUMENT);

    @Test
    void sendsOnlyWhatIsFilledIn() {
        final var form = create("");
        assertThat(form.text()).isEqualTo("{}");
        assertThat(form.missing()).containsExactly("name", "address");

        text(form, "name").setText("Ana");
        text(form, "age").setText("7");
        text(form, "score").setText("1.10");
        text(form, "vip").setText("false");
        text(object(form.root(), "address"), "zip").setText("007");

        assertThat(json(form.text())).isEqualTo(json("{\"name\":\"Ana\",\"age\":7,\"score\":1.10,\"vip\":false,\"address\":{\"zip\":\"007\"}}"));
        assertThat(form.text()).contains("1.10");
        assertThat(form.missing()).containsExactly("address.city");

        text(form, "age").setText("");
        text(object(form.root(), "address"), "zip").setText("");
        assertThat(json(form.text())).isEqualTo(json("{\"name\":\"Ana\",\"score\":1.10,\"vip\":false}"));
    }

    @Test
    void leavesTheRestAsItWas() {
        final var before = """
            {"id": 5, "name": "", "age": null, "score": "x", "unknown": {"a": [1, {"b": null}]}, "address": {}, "tags": [], "orders": null,
             "status": "OTHER", "anything": [1, "2"], "parent": {"name": "Ion", "extra": 1.50}}""";
        final var form = create(before);
        // Opened, but not changed
        object(form.root(), "parent").properties();
        assertThat(json(form.text())).isEqualTo(json(before));

        text(object(form.root(), "parent"), "name").setText("Dan");
        assertThat(json(form.text())).isEqualTo(json(before.replace("Ion", "Dan")));
    }

    @Test
    void changesLists() {
        final var form = create("{\"tags\": [\"a\", \"b\"]}");
        final var tags = (FormList) property(form.root(), "tags").getValue();
        tags.remove(tags.items().getFirst());
        tags.add();
        ((FormText) tags.items().getLast()).setText("c");
        final var orders = (FormList) property(form.root(), "orders").getValue();
        orders.add();
        assertThat(form.missing()).containsExactly("name", "address", "orders[0].sku");
        text(orders.items().getFirst(), "sku").setText("X");
        orders.copy(orders.items().getFirst());
        text(orders.items().getLast(), "qty").setText("2");
        assertThat(json(form.text())).isEqualTo(json("{\"tags\":[\"b\",\"c\"],\"orders\":[{\"sku\":\"X\"},{\"sku\":\"X\",\"qty\":2}]}"));

        tags.items().forEach(tags::remove);
        orders.items().forEach(orders::remove);
        assertThat(json(form.text())).isEqualTo(json("{\"tags\":[]}"));
    }

    @Test
    void addsPropertiesWithAnyName() {
        final var form = create("");
        final var scores = object(form.root(), "scores");
        assertThat(scores.isOpen()).isTrue();
        assertThat(((FormObject) form.root()).isOpen()).isFalse();
        scores.add();
        final var added = scores.properties().getFirst();
        ((FormText) added.getValue()).setText("9");
        assertThat(form.text()).isEqualTo("{}");
        added.rename("math");
        assertThat(json(form.text())).isEqualTo(json("{\"scores\":{\"math\":9}}"));
    }

    @Test
    void takesVariablesAndWrongValues() {
        final var form = create("{\"age\": {{age}}, \"address\": {{address}}}");
        assertThat(text(form, "age").getText()).isEqualTo("{{age}}");
        text(form, "vip").setText("{{vip}}");
        text(form, "name").setText("{{name}}");
        assertThat(text(form, "vip").isWrong()).isFalse();
        text(form, "score").setText("many");
        assertThat(text(form, "score").isWrong()).isTrue();

        assertThat(form.text().replaceAll("\\s", ""))
            .isEqualTo("{\"name\":\"{{name}}\",\"age\":{{age}},\"score\":\"many\",\"vip\":{{vip}},\"address\":{{address}}}");
    }

    @Test
    void takesJsonWhereNothingIsKnown() {
        final var form = create("");
        final var anything = (FormJson) property(form.root(), "anything").getValue();
        anything.setText("{\"a\": 1}");
        assertThat(json(form.text())).isEqualTo(json("{\"anything\":{\"a\":1}}"));

        anything.setText("{\"a\"");
        assertThat(anything.isWrong()).isTrue();
        assertThatThrownBy(form::text).isInstanceOf(ApiException.class);
    }

    @Test
    void makesAFormWithoutASchema() {
        final var form = BodyForm.create(SCHEMAS, MissingNode.getInstance(), json("[{\"a\": 1, \"b\": true}]"));
        final var item = ((FormList) form.root()).items().getFirst();
        text(item, "a").setText("2");
        assertThat(json(form.text())).isEqualTo(json("[{\"a\":2,\"b\":true}]"));
    }

    @Test
    void doesNotShowWhatOnlyTheServerSets() {
        assertThat(((FormObject) create("").root()).properties()).extracting(FormObject.Property::getName).doesNotContain("id").contains("parent");
    }

    private static BodyForm create(String text) {
        return BodyForm.create(SCHEMAS, DOCUMENT.path("Customer"), BodyText.parse(text).orElse(MissingNode.getInstance()));
    }

    private static FormText text(BodyForm form, String name) {
        return text(form.root(), name);
    }

    private static FormText text(FormValue object, String name) {
        return (FormText) property(object, name).getValue();
    }

    private static FormObject object(FormValue object, String name) {
        return (FormObject) property(object, name).getValue();
    }

    private static FormObject.Property property(FormValue object, String name) {
        return ((FormObject) object).properties().stream().filter(property -> property.getName().equals(name)).findFirst().orElseThrow();
    }

    private static JsonNode json(String text) {
        return Json.parse(text).orElseThrow();
    }

}
