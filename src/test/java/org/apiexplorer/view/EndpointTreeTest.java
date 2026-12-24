package org.apiexplorer.view;

import javafx.scene.control.TreeItem;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.openapi.Operation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EndpointTreeTest {

    private static final Operation LIST = operation("GET", "/orders", "Orders");
    private static final Operation CREATE = operation("POST", "/orders", "Orders");
    private static final Operation CUSTOMERS = operation("GET", "/customers", "Customers");

    private final EndpointTree tree = new EndpointTree();
    private final List<Operation> opened = new ArrayList<>();

    /** The controls need JavaFX, even when there is no window. */
    @BeforeAll
    static void startJavaFx() {
        JavaFx.start();
    }

    @BeforeEach
    void showTheEndpoints() {
        tree.setOnSelected(opened::add);
        tree.setOperations(List.of(LIST, CREATE, CUSTOMERS), null, HandyEndpoints.NONE);
    }

    @Test
    void showsTheFavoriteAndTheRecentOnesFirst() {
        assertThat(rows()).containsExactly("Orders: GET /orders, POST /orders", "Customers: GET /customers");

        // One of them is no longer in the document
        tree.setEndpoints(new HandyEndpoints(List.of("GET /customers", "GET /old"), List.of("POST /orders")));

        assertThat(rows()).containsExactly("Favorites: GET /customers", "Recent: POST /orders", "Orders: GET /orders, POST /orders",
            "Customers: GET /customers");
    }

    @Test
    void findsEachEndpointOnce() {
        tree.setEndpoints(new HandyEndpoints(List.of("GET /customers"), List.of("POST /orders")));

        tree.filter("get");
        assertThat(rows()).containsExactly("Orders: GET /orders", "Customers: GET /customers");

        tree.filter("");
        assertThat(rows()).hasSize(4);
    }

    @Test
    void leavesTheRestOfTheTreeAsItIs() {
        group(1).setExpanded(false);
        select(0, 1);
        opened.clear();

        tree.setEndpoints(HandyEndpoints.NONE.withRecent("POST /orders"));

        assertThat(group(2).isExpanded()).isFalse();
        final var selected = tree.getSelectionModel().getSelectedItem();
        assertThat(selected.getValue().operation()).isEqualTo(CREATE);
        assertThat(selected.getParent()).isEqualTo(group(1));
        assertThat(tree.getSelectionModel().getSelectedIndex()).isEqualTo(tree.getRow(selected));
        // Nothing was chosen by the user
        assertThat(opened).isEmpty();
    }

    @Test
    void followsTheSelectedEndpointInItsGroup() {
        final var recent = HandyEndpoints.NONE.withRecent("POST /orders").withRecent("GET /customers");
        tree.setEndpoints(recent);
        select(0, 1);
        assertThat(opened).containsExactly(CREATE);

        // It is sent, then it becomes a favorite, then it no longer is one
        tree.setEndpoints(recent.withRecent("POST /orders"));
        assertThat(tree.getSelectionModel().getSelectedItem()).isEqualTo(group(0).getChildren().getFirst());

        tree.setEndpoints(recent.withFavorite("POST /orders"));
        assertThat(tree.getSelectionModel().getSelectedItem()).isEqualTo(group(0).getChildren().getFirst());

        tree.setEndpoints(recent.withFavorite("POST /orders").withoutFavorite("POST /orders"));
        assertThat(tree.getSelectionModel().getSelectedItem()).isEqualTo(group(1).getChildren().getLast());
        assertThat(opened).containsExactly(CREATE);
    }

    private void select(int group, int item) {
        tree.getSelectionModel().select(group(group).getChildren().get(item));
    }

    private TreeItem<EndpointTree.Entry> group(int index) {
        return tree.getRoot().getChildren().get(index);
    }

    private List<String> rows() {
        return tree.getRoot().getChildren().stream().map(group -> group.getValue().tag() + ": "
            + String.join(", ", group.getChildren().stream().map(item -> item.getValue().operation().key()).toList())).toList();
    }

    private static Operation operation(String method, String path, String tag) {
        return new Operation(method, path, "", tag, "", "", false, List.of(), null, "application/json", Set.of());
    }

}
