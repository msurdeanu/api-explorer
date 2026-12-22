package org.apiexplorer.http;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.OAuthLogin;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Obtains OAuth 2 tokens, and renews them when they expire. They are kept only in memory.
 */
@RequiredArgsConstructor
public class OAuthTokens {

    /** A token is renewed a little before it expires, so that it is still good when it reaches the server. */
    private static final long EARLY_SECONDS = 30;

    private final HttpExecutor executor;
    private final BrowserLogin browserLogin;
    private final Map<OAuthLogin, Entry> entries = new ConcurrentHashMap<>();

    /**
     * A token which is still good. It may wait for the user to log in, and an interrupt of the thread gives up.
     *
     * @param login with its variables already filled in
     */
    public String find(OAuthLogin login) throws InterruptedException {
        final var entry = entries.computeIfAbsent(login, _ -> new Entry());
        // Two endpoints sent at once need a single login
        entry.lock.lockInterruptibly();
        try {
            if (entry.token == null || entry.token.isExpired()) {
                entry.token = obtain(login, entry.token == null ? "" : entry.token.refreshToken());
            }
            return entry.token.value();
        } finally {
            entry.lock.unlock();
        }
    }

    /**
     * Whether the next token needs the user to log in with the browser.
     */
    public boolean needsBrowser(OAuthLogin login) {
        if (login.flow() != OAuthLogin.Flow.BROWSER) {
            return false;
        }
        final var entry = entries.get(login);
        final var token = entry == null ? null : entry.token;
        return token == null || token.isExpired() && token.refreshToken().isEmpty();
    }

    /**
     * Makes the next request use a new token, because the server refused this one.
     */
    public void expire(OAuthLogin login) {
        final var entry = entries.get(login);
        // When the lock is taken, a new token is already on its way
        if (entry != null && entry.lock.tryLock()) {
            try {
                entry.token = entry.token == null ? null : new Token(entry.token.value(), entry.token.refreshToken(), Instant.MIN);
            } finally {
                entry.lock.unlock();
            }
        }
    }

    /**
     * Forgets all the tokens, after the user changed how they are obtained.
     */
    public void clear() {
        entries.clear();
    }

    private Token obtain(OAuthLogin login, String refreshToken) throws InterruptedException {
        final var endpoints = findEndpoints(login);
        if (!refreshToken.isEmpty()) {
            final var answer = ask(login, endpoints.token(), Map.of("grant_type", "refresh_token", "refresh_token", refreshToken));
            if (isToken(answer)) {
                return read(answer, refreshToken);
            }
            // It has expired too, so the user has to log in again
        }
        final var fields = new LinkedHashMap<String, String>();
        switch (login.flow()) {
            case CLIENT_CREDENTIALS -> fields.put("grant_type", "client_credentials");
            case PASSWORD -> {
                fields.put("grant_type", "password");
                fields.put("username", login.user());
                fields.put("password", login.password());
            }
            // In the browser
            default -> {
                final var code = browserLogin.ask(login, endpoints.authorization());
                fields.put("grant_type", "authorization_code");
                fields.put("code", code.value());
                fields.put("redirect_uri", login.redirectUrl());
                fields.put("code_verifier", code.verifier());
            }
        }
        // With a code, the scopes were already asked for in the browser
        if (login.flow() != OAuthLogin.Flow.BROWSER && !login.scope().isEmpty()) {
            fields.put("scope", login.scope());
        }
        final var answer = ask(login, endpoints.token(), fields);
        if (!isToken(answer)) {
            throw new ApiException("No token from " + endpoints.token() + ": " + explain(answer));
        }
        return read(answer, "");
    }

    private Endpoints findEndpoints(OAuthLogin login) throws InterruptedException {
        if (login.clientId().isEmpty() && login.flow() != OAuthLogin.Flow.PASSWORD) {
            throw new ApiException("Enter the client id in Authorize.");
        }
        if (!login.tokenUrl().endsWith(OAuthLogin.DISCOVERY)) {
            return new Endpoints(createUri(login.tokenUrl()), login.authorizationUrl());
        }
        final var answer = executor.send(new ApiRequest("GET", createUri(login.tokenUrl()), List.of(new Header("Accept", "application/json")),
            new RequestBody.None()));
        if (answer.status() != 200 || text(answer, "token_endpoint").isEmpty()) {
            throw new ApiException("No OpenID Connect configuration at " + login.tokenUrl() + ": " + answer.statusText());
        }
        // An address entered by the user wins
        final var authorization = login.authorizationUrl().isEmpty() ? text(answer, "authorization_endpoint") : login.authorizationUrl();
        return new Endpoints(createUri(text(answer, "token_endpoint")), authorization);
    }

    private static URI createUri(String address) {
        if (!address.matches("(?i)https?://.+")) {
            throw new ApiException("The address of the token must start with http:// or https://. Enter it in Authorize.");
        }
        try {
            return URI.create(address);
        } catch (IllegalArgumentException exception) {
            throw new ApiException("Not a valid address: " + address, exception);
        }
    }

    /**
     * Sends the secret of the client in the header, which is the standard. Some servers want it among the fields.
     */
    private ApiResponse ask(OAuthLogin login, URI address, Map<String, String> fields) throws InterruptedException {
        if (!login.clientSecret().isEmpty()) {
            final var client = encode(login.clientId()) + ":" + encode(login.clientSecret());
            final var basic = "Basic " + Base64.getEncoder().encodeToString(client.getBytes(StandardCharsets.UTF_8));
            final var answer = send(address, fields, List.of(new Header("Authorization", basic)));
            if (answer.status() != 401 && !"invalid_client".equals(text(answer, "error"))) {
                return answer;
            }
        }
        final var all = new LinkedHashMap<>(fields);
        all.put("client_id", login.clientId());
        all.put("client_secret", login.clientSecret());
        all.values().removeIf(String::isEmpty);
        return send(address, all, List.of());
    }

    private ApiResponse send(URI address, Map<String, String> fields, List<Header> headers) throws InterruptedException {
        final var all = new ArrayList<>(headers);
        all.add(new Header("Accept", "application/json"));
        final var form = fields.entrySet().stream().map(field -> new RequestBody.Field(field.getKey(), field.getValue(), null, "")).toList();
        return executor.send(new ApiRequest("POST", address, all, new RequestBody.Form("application/x-www-form-urlencoded", form)));
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static boolean isToken(ApiResponse answer) {
        return answer.status() / 100 == 2 && !text(answer, "access_token").isEmpty();
    }

    /**
     * @param refreshToken the one used, which stays good when the answer has no other
     */
    private static Token read(ApiResponse answer, String refreshToken) {
        final var renewed = text(answer, "refresh_token");
        final var seconds = answer.json().path("expires_in").asLong(-1);
        // Without a time, it is good until the server refuses it
        final var end = seconds < 0 ? Instant.MAX : Instant.now().plusSeconds(seconds - Math.min(EARLY_SECONDS, seconds / 2));
        return new Token(text(answer, "access_token"), renewed.isEmpty() ? refreshToken : renewed, end);
    }

    private static String explain(ApiResponse answer) {
        final var error = text(answer, "error");
        final var description = text(answer, "error_description");
        return answer.statusText() + (error.isEmpty() ? "" : ", " + error) + (description.isEmpty() ? "" : " — " + description);
    }

    private static String text(ApiResponse answer, String name) {
        final JsonNode json = answer.json();
        return json == null ? "" : json.path(name).asString("");
    }

    private record Endpoints(URI token, String authorization) {
    }

    private record Token(String value, String refreshToken, Instant end) {

        private boolean isExpired() {
            return !Instant.now().isBefore(end);
        }

        @Override
        public String toString() {
            // It must not reach the log
            return "Token[" + end + "]";
        }

    }

    private static final class Entry {

        private final ReentrantLock lock = new ReentrantLock();
        private volatile Token token;

    }

}
