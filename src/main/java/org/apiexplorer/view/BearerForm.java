package org.apiexplorer.view;

import javafx.scene.control.ComboBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.domain.OAuthLogin.Flow;
import org.apiexplorer.openapi.SecurityScheme;

import java.util.Arrays;
import java.util.Optional;

/**
 * A token entered by the user, or how to obtain one.
 */
final class BearerForm extends VBox {

    private final SecurityScheme scheme;
    private final OAuthLogin saved;
    private final Runnable onResized;

    private final ComboBox<Choice> choices = new ComboBox<>();
    private final GridPane grid = new GridPane(8, 6);

    private final PasswordField token = new PasswordField();
    private final TextField tokenUrl = new TextField();
    private final TextField authorizationUrl = new TextField();
    private final TextField redirectUrl = new TextField(OAuthLogin.DEFAULT_REDIRECT);
    private final TextField clientId = new TextField();
    private final PasswordField clientSecret = new PasswordField();
    private final TextField user = new TextField();
    private final PasswordField password = new PasswordField();
    private final TextField scope = new TextField();

    /**
     * @param savedToken what was entered before, or an empty text
     * @param saved      how the token was obtained before, or null
     * @param onResized  called when other fields are shown
     */
    BearerForm(SecurityScheme scheme, String savedToken, OAuthLogin saved, Runnable onResized) {
        super(6);
        this.scheme = scheme;
        this.saved = saved;
        this.onResized = onResized;
        token.setText(savedToken);
        token.setPromptText("Token");
        tokenUrl.setPromptText("https://login.company.com/token, or the address which ends with " + OAuthLogin.DISCOVERY);
        authorizationUrl.setPromptText("Not needed when the address above ends with " + OAuthLogin.DISCOVERY);
        clientSecret.setPromptText("Empty for a public client");
        if (saved != null) {
            clientId.setText(saved.clientId());
            clientSecret.setText(saved.clientSecret());
            user.setText(saved.user());
            password.setText(saved.password());
            scope.setText(saved.scope());
            if (!saved.redirectUrl().isEmpty()) {
                redirectUrl.setText(saved.redirectUrl());
            }
        }
        final var names = new ColumnConstraints();
        names.setMinWidth(USE_PREF_SIZE);
        final var fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(names, fields);

        choices.getItems().setAll(Choice.values());
        choices.setConverter(new TextConverter<>(choice -> choice.label));
        choices.setOnAction(_ -> showFields());
        choices.setValue(firstChoice(savedToken));
        getChildren().addAll(choices, grid);
        showFields();
    }

    /**
     * The token entered by the user, or an empty text when it has to be obtained.
     */
    String readToken() {
        return choices.getValue() == Choice.TOKEN ? token.getText() : "";
    }

    /**
     * How to obtain the token, unless nothing was entered.
     */
    Optional<OAuthLogin> readLogin() {
        final var flow = choices.getValue().flow;
        if (flow == null || clientId.getText().isBlank() && user.getText().isBlank()) {
            return Optional.empty();
        }
        final var inBrowser = flow == Flow.BROWSER;
        final var withPassword = flow == Flow.PASSWORD;
        return Optional.of(new OAuthLogin(flow, tokenUrl.getText(), inBrowser ? authorizationUrl.getText() : "",
            inBrowser ? redirectUrl.getText() : "", clientId.getText(), clientSecret.getText(), withPassword ? user.getText() : "",
            withPassword ? password.getText() : "", scope.getText()));
    }

    /**
     * What was used before, else what the document proposes.
     */
    private Choice firstChoice(String savedToken) {
        final var login = saved != null ? saved : savedToken.isEmpty() ? scheme.logins().stream().findFirst().orElse(null) : null;
        return Arrays.stream(Choice.values()).filter(choice -> choice.flow == (login == null ? null : login.flow())).findFirst().orElse(Choice.TOKEN);
    }

    private void showFields() {
        final var flow = choices.getValue().flow;
        final var proposed = scheme.logins().stream().filter(login -> login.flow() == flow).findFirst();
        (saved != null && saved.flow() == flow ? Optional.of(saved) : proposed).ifPresent(login -> {
            tokenUrl.setText(login.tokenUrl());
            authorizationUrl.setText(login.authorizationUrl());
        });
        scope.setPromptText(proposed.map(OAuthLogin::scope).filter(scopes -> !scopes.isEmpty()).map(scopes -> "Some of: " + scopes)
            .orElse("Separated by spaces, or empty"));

        grid.getChildren().clear();
        switch (choices.getValue()) {
            case TOKEN -> addRow("Token", token);
            case CLIENT_CREDENTIALS -> {
                addRow("Token address", tokenUrl);
                addClient();
            }
            case BROWSER -> {
                addRow("Token address", tokenUrl);
                addRow("Login page", authorizationUrl);
                addClient();
                addRow("Redirect address", redirectUrl);
                grid.add(Nodes.wrapped("The login server must accept the redirect address for this client.", "hint", "small"), 1, grid.getRowCount());
            }
            // With the password of the user
            default -> {
                addRow("Token address", tokenUrl);
                addRow("User", user);
                addRow("Password", password);
                addClient();
            }
        }
        onResized.run();
    }

    private void addClient() {
        addRow("Client id", clientId);
        addRow("Client secret", clientSecret);
        addRow("Scopes", scope);
    }

    private void addRow(String name, TextInputControl field) {
        grid.addRow(grid.getRowCount(), Nodes.label(name), field);
    }

    private enum Choice {
        TOKEN("A token I already have", null),
        CLIENT_CREDENTIALS("OAuth 2 — client credentials", Flow.CLIENT_CREDENTIALS),
        BROWSER("OAuth 2 — login in the browser", Flow.BROWSER),
        PASSWORD("OAuth 2 — user and password", Flow.PASSWORD);

        private final String label;
        /** Null for a token entered by the user. */
        private final Flow flow;

        Choice(String label, Flow flow) {
            this.label = label;
            this.flow = flow;
        }

    }

}
