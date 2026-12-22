package org.apiexplorer.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.OAuthLogin;

import java.awt.Desktop;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Lets the user log in with the browser, and waits on this computer for the code which the login server sends back.
 */
@RequiredArgsConstructor
public class BrowserLogin {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MINUTES = 5;

    private final Consumer<URI> browser;

    /**
     * Uses the browser of the system.
     */
    public BrowserLogin() {
        this(BrowserLogin::openBrowser);
    }

    /**
     * Waits until the user has logged in. An interrupt of the thread gives up.
     */
    Code ask(OAuthLogin login, String authorizationUrl) throws InterruptedException {
        final var redirect = parseRedirect(login.redirectUrl());
        final var state = createRandom();
        final var verifier = createRandom();
        final var answer = new CompletableFuture<String>();
        final var server = listen(redirect, state, answer);
        try {
            browser.accept(createAddress(login, authorizationUrl, state, verifier));
            return new Code(answer.get(MINUTES, TimeUnit.MINUTES), verifier);
        } catch (ExecutionException exception) {
            throw new ApiException(exception.getCause().getMessage(), exception.getCause());
        } catch (TimeoutException exception) {
            throw new ApiException("The login in the browser was not finished in " + MINUTES + " minutes.", exception);
        } finally {
            // Leaves a second for the page which says that the login is done
            server.stop(1);
        }
    }

    private static URI parseRedirect(String redirectUrl) {
        try {
            final var redirect = URI.create(redirectUrl);
            // Only this computer may receive the code
            if ("http".equals(redirect.getScheme()) && List.of("localhost", "127.0.0.1").contains(redirect.getHost()) && redirect.getPort() > 0) {
                return redirect;
            }
        } catch (IllegalArgumentException ignored) {
            // The same message as for the others
        }
        throw new ApiException("The redirect address must look like " + OAuthLogin.DEFAULT_REDIRECT + ", but it is: " + redirectUrl);
    }

    private static HttpServer listen(URI redirect, String state, CompletableFuture<String> answer) {
        try {
            final var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), redirect.getPort()), 0);
            server.createContext("/", exchange -> receive(exchange, redirect, state, answer));
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ApiException("The port " + redirect.getPort() + " of the redirect address is used by another program or by another login.", exception);
        }
    }

    private static void receive(HttpExchange exchange, URI redirect, String state, CompletableFuture<String> answer) throws IOException {
        final var path = redirect.getPath().isEmpty() ? "/" : redirect.getPath();
        final var query = parseQuery(exchange.getRequestURI().getRawQuery());
        // Anything else comes from another page, not from this login
        if (!path.equals(exchange.getRequestURI().getPath()) || !state.equals(query.get("state"))) {
            respond(exchange, 404, "This is not the login which API Explorer waits for.");
        } else if (query.containsKey("code")) {
            respond(exchange, 200, "You are logged in. You can close this page and go back to API Explorer.");
            answer.complete(query.get("code"));
        } else {
            respond(exchange, 200, "The login failed. API Explorer shows the reason.");
            answer.completeExceptionally(new ApiException("The login server refused the login: " + query.getOrDefault("error", "no code")
                + (query.containsKey("error_description") ? " — " + query.get("error_description") : "")));
        }
    }

    private static void respond(HttpExchange exchange, int status, String text) throws IOException {
        final var body = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, body.length);
        try (exchange) {
            exchange.getResponseBody().write(body);
        }
    }

    private static Map<String, String> parseQuery(String query) {
        final var values = new HashMap<String, String>();
        for (final var pair : (query == null ? "" : query).split("&")) {
            final var equal = pair.indexOf('=');
            if (equal > 0) {
                values.put(pair.substring(0, equal), URLDecoder.decode(pair.substring(equal + 1), StandardCharsets.UTF_8));
            }
        }
        return values;
    }

    private static URI createAddress(OAuthLogin login, String authorizationUrl, String state, String verifier) {
        if (!authorizationUrl.matches("(?i)https?://.+")) {
            throw new ApiException("The address of the login page must start with http:// or https://");
        }
        final var fields = new ArrayList<>(List.of(field("response_type", "code"), field("client_id", login.clientId()),
            field("redirect_uri", login.redirectUrl()), field("state", state), field("code_challenge", createChallenge(verifier)),
            field("code_challenge_method", "S256")));
        if (!login.scope().isEmpty()) {
            fields.add(field("scope", login.scope()));
        }
        try {
            return URI.create(authorizationUrl + (authorizationUrl.contains("?") ? "&" : "?") + FormEncoder.encodeQuery(fields));
        } catch (IllegalArgumentException exception) {
            throw new ApiException("Not a valid address: " + authorizationUrl, exception);
        }
    }

    private static RequestBody.Field field(String name, String value) {
        return new RequestBody.Field(name, value, null, "");
    }

    private static String createRandom() {
        final var bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return encode(bytes);
    }

    private static String createChallenge(String verifier) {
        try {
            return encode(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java has SHA-256", exception);
        }
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void openBrowser(URI address) {
        try {
            Desktop.getDesktop().browse(address);
        } catch (IOException | UnsupportedOperationException exception) {
            throw new ApiException("The browser could not be opened for the login.", exception);
        }
    }

    /**
     * What the login server gave, to be exchanged for a token.
     *
     * @param verifier proves that the token is asked for by who started the login
     */
    record Code(String value, String verifier) {
    }

}
