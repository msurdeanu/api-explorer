package org.apiexplorer.view;

import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.openapi.SecurityScheme;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Asks for the credentials of an API.
 */
final class CredentialsDialog extends Dialog<ButtonType> {

    private final ApiSession session;
    private final Environment environment;
    private final Map<String, String> credentials;
    private final Map<String, OAuthLogin> logins;
    private final Map<String, Supplier<String>> values = new LinkedHashMap<>();
    private final Map<String, Supplier<Optional<OAuthLogin>>> loginValues = new LinkedHashMap<>();

    CredentialsDialog(Window owner, ApiSession session) {
        this.session = session;
        environment = session.environment();
        credentials = session.secretsOf(environment).credentials();
        logins = session.secretsOf(environment).logins();
        initOwner(owner);
        setTitle("Authorize");
        setHeaderText("For the environment " + environment.name() + ". " + (session.secretService().isPersistent()
            ? "The credentials are kept encrypted on this computer, and never in the workspace."
            : "The credentials are kept only until the application is closed."));
        final var content = new VBox(18);
        session.document().securitySchemes().forEach(scheme -> content.getChildren().add(createField(scheme)));
        final var scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPrefWidth(620);
        scroll.setMaxHeight(620);
        getDialogPane().setContent(scroll);
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
    }

    /**
     * @return whether the user has changed them
     */
    boolean askAndSave() {
        if (showAndWait().filter(ButtonType.OK::equals).isPresent()) {
            // Those of a scheme which the document no longer has are kept
            final var entered = new HashMap<>(credentials);
            values.forEach((name, value) -> entered.put(name, value.get()));
            final var enteredLogins = new HashMap<>(logins);
            loginValues.forEach((name, value) -> value.get().ifPresentOrElse(login -> enteredLogins.put(name, login), () -> enteredLogins.remove(name)));
            session.saveCredentials(environment, entered, enteredLogins);
            return true;
        }
        return false;
    }

    private VBox createField(SecurityScheme scheme) {
        final var saved = credentials.getOrDefault(scheme.name(), "");
        final var box = new VBox(6, Nodes.label(scheme.name() + " — " + describe(scheme), "parameter-name"));
        if (!scheme.description().isBlank()) {
            box.getChildren().add(Nodes.wrapped(scheme.description().strip(), "hint", "small"));
        }
        if (scheme.kind() == SecurityScheme.Kind.BEARER) {
            final var form = new BearerForm(scheme, saved, logins.get(scheme.name()), this::fitContent);
            box.getChildren().add(form);
            values.put(scheme.name(), form::readToken);
            loginValues.put(scheme.name(), form::readLogin);
            return box;
        }
        final var secret = new PasswordField();
        HBox.setHgrow(secret, Priority.ALWAYS);
        if (scheme.kind() == SecurityScheme.Kind.BASIC) {
            final var colon = saved.indexOf(':');
            final var user = new TextField(colon < 0 ? "" : saved.substring(0, colon));
            user.setPromptText("User");
            secret.setPromptText("Password");
            secret.setText(saved.substring(colon + 1));
            box.getChildren().add(new HBox(8, user, secret));
            values.put(scheme.name(), () -> user.getText().isEmpty() ? "" : user.getText() + ":" + secret.getText());
        } else {
            secret.setText(saved);
            secret.setPromptText("Key");
            box.getChildren().add(secret);
            values.put(scheme.name(), secret::getText);
        }
        return box;
    }

    private void fitContent() {
        final var scene = getDialogPane().getScene();
        if (scene != null && scene.getWindow() != null) {
            scene.getWindow().sizeToScene();
        }
    }

    private static String describe(SecurityScheme scheme) {
        return switch (scheme.kind()) {
            case BASIC -> "user and password";
            case BEARER -> "bearer token";
            case API_KEY -> "key sent as " + scheme.parameterName();
        };
    }

}
