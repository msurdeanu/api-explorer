package org.apiexplorer.view;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.TreeItem;
import javafx.scene.layout.VBox;
import org.apiexplorer.form.BodyForm;
import org.apiexplorer.http.ApiResponse;
import org.apiexplorer.json.Difference;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonDiff;
import org.apiexplorer.json.ListMatching;
import org.apiexplorer.openapi.Schemas;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JavaFX becomes slow, or stops for good, with too many controls at once.
 */
class BigContentTest {

    @BeforeAll
    static void startJavaFx() {
        JavaFx.start();
    }

    @Test
    void groupsTheRowsOfALongComparison() throws Exception {
        final var first = json(2500, i -> "{\"id\": " + i + ", \"v\": 1}");
        final var second = json(2500, i -> "{\"id\": " + i + ", \"v\": " + (i == 1200 ? 2 : 1) + "}");
        final var difference = JsonDiff.compare(first, second, Set.of(), ListMatching.AUTOMATIC);

        final var groups = JavaFx.call(() -> {
            final var tree = new DifferenceTree("DEV", "TEST", _ -> { });
            tree.show(difference);
            return List.copyOf(tree.getRoot().getChildren());
        });

        assertThat(groups).extracting(group -> group.getValue().name()).containsExactly("[id=0] … [id=999]", "[id=1000] … [id=1999]", "[id=2000] … [id=2499]");
        assertThat(groups).extracting(TreeItem::isExpanded).containsExactly(false, true, false);
        assertThat(groups.stream().flatMap(group -> group.getChildren().stream()).map(TreeItem::getValue)).isEqualTo(difference.children());
        assertThat(groups.get(1).getChildren().get(200)).returns(true, TreeItem::isExpanded).returns(Difference.Kind.INSIDE, item -> item.getValue().kind());
    }

    @Test
    void showsOnlyTheFirstColumnsOfADictionary() throws Exception {
        final var few = JavaFx.call(() -> columns(200));
        assertThat(few).hasSize(201).endsWith("k199").doesNotContain("first 200 of 200 columns");

        final var many = JavaFx.call(() -> columns(3000));
        assertThat(many).hasSize(202).startsWith("first 200 of 3000 columns", "#", "k0").endsWith("k199");
    }

    /**
     * The titles of the columns, after the notice about those which are left out.
     */
    private static List<String> columns(int names) {
        final var body = "[" + IntStream.range(0, names).mapToObj(i -> "{\"k" + i + "\": 1}").collect(Collectors.joining(",")) + "]";
        final var settings = new ViewSettings(true, true, true, true, true, true, true, true, true);
        final var response = new ApiResponse(200, List.of(), body.getBytes(StandardCharsets.UTF_8), "", Json.parse(body).orElseThrow(), Duration.ZERO);
        final var explorer = new JsonExplorer(ResponseContent.of(response, settings), settings, new TableInput());
        final var titles = new ArrayList<String>();
        find(explorer, Label.class).stream().filter(Node::isVisible).map(Label::getText)
            .filter(text -> text.endsWith("columns")).forEach(titles::add);
        find(explorer, TableView.class).getFirst().getColumns().forEach(column -> titles.add(((TableColumn<?, ?>) column).getText()));
        return titles;
    }

    @Test
    void opensTheFieldsOfABigFormOnDemand() throws Exception {
        final var objects = IntStream.range(0, 20).mapToObj(i -> "\"o" + i + "\": " + object(30, "\"x\"")).collect(Collectors.joining(",", "{", "}"));

        JavaFx.run(() -> {
            final var form = form(objects);
            final var boxes = find(form, TitledPane.class);
            assertThat(boxes).hasSize(20);
            // Each property has a field for its name and one for its value
            assertThat(boxes.stream().filter(TitledPane::isExpanded)).hasSize(3);
            assertThat(find(form, TextField.class)).hasSize(180);

            boxes.getLast().setExpanded(true);
            assertThat(find(form, TextField.class)).hasSize(240);
        });
    }

    @Test
    void showsTheItemsOfALongListOnDemand() throws Exception {
        JavaFx.run(() -> {
            final var form = form("[" + IntStream.range(0, 90).mapToObj(_ -> object(4, "\"x\"")).collect(Collectors.joining(",")) + "]");
            final var items = ((VBox) form.getContent()).getChildren();
            assertThat(items).hasSize(21);
            assertThat(((Hyperlink) items.get(19)).getText()).isEqualTo("Show 71 more items");

            // The new one goes at the end, after those which are not shown yet
            ((Hyperlink) items.getLast()).fire();
            assertThat(items).hasSize(22);
            assertThat(numbers(items)).endsWith("#18", "#90");

            for (int shown = 19; shown < 90; shown += 19) {
                ((Hyperlink) items.get(shown)).fire();
            }
            assertThat(numbers(items)).containsExactlyElementsOf(IntStream.rangeClosed(0, 90).mapToObj(i -> "#" + i).toList());
        });
    }

    private static List<String> numbers(List<Node> items) {
        return items.stream().flatMap(item -> find(item, Label.class).stream()).map(Label::getText)
            .filter(text -> text.matches("#\\d+")).toList();
    }

    private static JsonForm form(String body) {
        final var schemas = new Schemas(Json.parse("{}").orElseThrow());
        return new JsonForm(BodyForm.create(schemas, Json.parse("{}").orElseThrow(), Json.parse(body).orElseThrow()), () -> { });
    }

    private static String object(int properties, String value) {
        return IntStream.range(0, properties).mapToObj(i -> "\"p" + i + "\": " + value).collect(Collectors.joining(",", "{", "}"));
    }

    private static JsonNode json(int size, IntFunction<String> item) {
        return Json.parse(IntStream.range(0, size).mapToObj(item).collect(Collectors.joining(",", "[", "]"))).orElseThrow();
    }

    /**
     * What is in a control, without a window to look for it.
     */
    private static <T> List<T> find(Node node, Class<T> type) {
        final var found = new ArrayList<T>();
        if (type.isInstance(node)) {
            found.add(type.cast(node));
        }
        final var children = switch (node) {
            case TitledPane pane -> List.of(pane.getContent());
            case ScrollPane pane -> List.of(pane.getContent());
            case SplitPane pane -> pane.getItems();
            case Parent parent -> parent.getChildrenUnmodifiable();
            default -> List.<Node>of();
        };
        children.forEach(child -> found.addAll(find(child, type)));
        return found;
    }

}
