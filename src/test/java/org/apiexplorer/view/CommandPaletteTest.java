package org.apiexplorer.view;

import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import org.apiexplorer.openapi.Operation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class CommandPaletteTest {

    private final List<String> done = new ArrayList<>();
    private final List<Operation> operations = new ArrayList<>(List.of(operation("GET", "/orders", "The orders"), operation("GET", "/tests", "The tests")));
    private final List<Command> commands = new ArrayList<>(List.of(
        command(Command.REQUEST, "Compare with TEST").withHint("https://test.x"),
        command(Command.ENVIRONMENT, "Switch to TEST").withHint("https://test.x"),
        command(Command.ENVIRONMENT, "Switch to PROD").withHint("Production · https://prod.x"),
        command(Command.TAB, "Close the tab").withKeys(Command.shortcut(KeyCode.W)),
        command(Command.WINDOW, "Settings…").withHint("Theme, proxy")));
    private CommandPalette palette;
    private Button before;

    @BeforeAll
    static void startJavaFx() {
        JavaFx.start();
    }

    @BeforeEach
    void open() throws Exception {
        JavaFx.run(() -> {
            palette = new CommandPalette(() -> commands, () -> operations, operation -> done.add(operation.key()));
            before = new Button();
            final var _ = new Scene(new StackPane(before, palette));
            before.requestFocus();
            palette.open();
        });
    }

    @Test
    void showsTheCommandsWithoutTheEndpoints() throws Exception {
        assertThat(names("  ")).containsExactly("Compare with TEST", "Switch to TEST", "Switch to PROD", "Close the tab", "Settings…");
    }

    @Test
    void findsByAnyWords() throws Exception {
        assertThat(names("test sw")).containsExactly("Switch to TEST");
        assertThat(names("environment")).containsExactly("Switch to TEST", "Switch to PROD");
        assertThat(names("production")).containsExactly("Switch to PROD");
        assertThat(names("proxy")).containsExactly("Settings…");
        assertThat(names("nothing")).isEmpty();
    }

    @Test
    void showsTheNamedCommandsThenTheEndpointsThenTheOthers() throws Exception {
        commands.addFirst(command(Command.API, "Latest"));

        assertThat(names("test")).containsExactly("Compare with TEST", "Switch to TEST", "/tests", "Latest");
        assertThat(names("get orders")).containsExactly("/orders");
    }

    @Test
    void doesNotSendAnEndpointWhichIsOnlyLookedFor() throws Exception {
        commands.addFirst(command(Command.REQUEST, "Send the request").withHint("DELETE /orders?status=PAID"));

        assertThat(names("orders")).containsExactly("/orders");
        assertThat(names("delete orders paid")).isEmpty();
        assertThat(names("send")).containsExactly("Send the request");
    }

    @Test
    void doesNotShowTooManyEndpoints() throws Exception {
        IntStream.range(0, 1000).forEach(i -> operations.add(operation("GET", "/items/" + i, "")));

        assertThat(names("items")).hasSize(CommandPalette.MAX_ENDPOINTS);
    }

    @Test
    void runsWhatIsChosenWithTheKeys() throws Exception {
        press(KeyCode.ENTER);
        assertThat(done).as("Nothing is chosen yet").isEmpty();

        press(KeyCode.DOWN);
        press(KeyCode.DOWN);
        press(KeyCode.ENTER);
        assertThat(done).containsExactly("Switch to TEST");
        assertThat(palette.isOpen()).isFalse();
        assertThat(JavaFx.call(() -> before.getScene().getFocusOwner())).isEqualTo(before);

        JavaFx.run(palette::open);
        press(KeyCode.UP);
        press(KeyCode.ENTER);
        JavaFx.run(palette::open);
        type("/ord");
        press(KeyCode.ENTER);
        assertThat(done).containsExactly("Switch to TEST", "Settings…", "GET /orders");
    }

    @Test
    void goesAroundAndByPages() throws Exception {
        IntStream.range(0, 100).forEach(i -> commands.add(command(Command.API, "Open " + i)));
        JavaFx.run(palette::open);

        press(KeyCode.UP);
        assertThat(selected()).isEqualTo(104);
        press(KeyCode.DOWN);
        assertThat(selected()).isZero();
        press(KeyCode.PAGE_DOWN);
        press(KeyCode.PAGE_DOWN);
        assertThat(selected()).isEqualTo(22);
        press(KeyCode.PAGE_UP);
        press(KeyCode.PAGE_UP);
        press(KeyCode.PAGE_UP);
        assertThat(selected()).isZero();
    }

    @Test
    void closesWithoutDoingAnything() throws Exception {
        type("settings");
        press(KeyCode.ESCAPE);

        assertThat(palette.isOpen()).isFalse();
        assertThat(done).isEmpty();
    }

    @Test
    void writesTheKeysAsTheyArePressed() {
        assertThat(Command.shortcut(KeyCode.P, KeyCombination.SHIFT_DOWN).match(key(KeyCode.P, true, true))).isTrue();
        assertThat(Command.shortcut(KeyCode.P, KeyCombination.SHIFT_DOWN).match(key(KeyCode.P, false, true))).isFalse();
        assertThat(commands.get(3).isFor(key(KeyCode.W, false, true))).isTrue();
        assertThat(commands.getFirst().isFor(key(KeyCode.W, false, true))).isFalse();
    }

    private Command command(String category, String name) {
        return new Command(category, name, () -> done.add(name));
    }

    private List<String> names(String text) throws Exception {
        return JavaFx.call(() -> palette.find(text).stream().map(Command::name).toList());
    }

    private void type(String text) throws Exception {
        JavaFx.run(() -> ((TextField) palette.lookup(".text-field")).setText(text));
    }

    private void press(KeyCode code) throws Exception {
        JavaFx.run(() -> Event.fireEvent(palette.lookup(".text-field"), key(code, false, false)));
    }

    private int selected() throws Exception {
        return JavaFx.call(() -> ((ListView<?>) palette.lookup(".list-view")).getSelectionModel().getSelectedIndex());
    }

    private static KeyEvent key(KeyCode code, boolean shift, boolean control) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, false, false);
    }

    private static Operation operation(String method, String path, String summary) {
        return new Operation(method, path, "", "", summary, "", false, List.of(), null, "application/json", Set.of());
    }

}
