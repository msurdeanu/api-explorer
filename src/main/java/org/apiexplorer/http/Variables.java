package org.apiexplorer.http;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.json.Json;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the values of an environment in a request, in place of {@code {{name}}}.
 */
public final class Variables {

    static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([\\p{L}\\p{N}_.-]+)\\s*}}");
    private static final Pattern ORIGIN = Pattern.compile("^https?://[^/\\\\?#]+");

    private final Map<String, String> values;
    private final Set<String> missing = new LinkedHashSet<>();

    private Variables(Map<String, String> values) {
        this.values = values;
    }

    /**
     * Fills in the whole request. A name which the environment does not have is a mistake, because the server would get
     * the braces.
     */
    public static RequestInput fill(RequestInput input, Environment environment) {
        final var variables = new Variables(environment.variables());
        final var filled = variables.fillInput(input);
        variables.checkMissing(environment);
        return filled;
    }

    /**
     * Fills in how a token is obtained, but not its addresses. The variables are in the workspace, so somebody else could
     * change them and get the secrets.
     */
    public static OAuthLogin fill(OAuthLogin login, Environment environment) {
        final var variables = new Variables(environment.variables());
        final var filled = new OAuthLogin(login.flow(), login.tokenUrl(), login.authorizationUrl(), login.redirectUrl(),
            variables.fillText(login.clientId()), variables.fillText(login.clientSecret()), variables.fillText(login.user()),
            variables.fillText(login.password()), variables.fillText(login.scope()));
        variables.checkMissing(environment);
        return filled;
    }

    private void checkMissing(Environment environment) {
        if (!missing.isEmpty()) {
            final var secret = environment.secrets().containsAll(missing);
            throw new ApiException("The environment " + environment.name() + (secret ? " needs the value of the secret, which you can enter with Edit…: "
                : " does not have the variable: ") + String.join(", ", missing));
        }
    }

    /**
     * The part of the address of an environment which says who gets the requests, such as {@code https://test.company.com}.
     */
    public static String origin(Environment environment) {
        final var server = new Variables(environment.variables()).fillText(environment.server()).toLowerCase(Locale.ROOT);
        final var found = ORIGIN.matcher(server);
        return found.find() ? found.group() : server;
    }

    /**
     * The text with a number instead of each variable, to check whether the rest of it is right.
     */
    public static String neutralize(String text) {
        return PLACEHOLDER.matcher(text).replaceAll("0");
    }

    private RequestInput fillInput(RequestInput input) {
        final var parameters = new LinkedHashMap<>(input.values());
        parameters.replaceAll((_, texts) -> texts.stream().map(this::fillText).toList());
        final var credentials = new LinkedHashMap<>(input.credentials());
        credentials.replaceAll((_, secret) -> fillText(secret));
        final var headers = input.headers().stream().map(header -> new Header(header.name(), fillText(header.value()))).toList();
        return new RequestInput(fillText(input.server()), parameters, fillBody(input.body()), headers, credentials);
    }

    private RequestBody fillBody(RequestBody body) {
        return switch (body) {
            case RequestBody.Text text -> new RequestBody.Text(text.contentType(), fillText(text.text(), text.contentType()));
            case RequestBody.Form form -> new RequestBody.Form(form.contentType(), fillFields(form.fields()));
            default -> body;
        };
    }

    private List<RequestBody.Field> fillFields(List<RequestBody.Field> fields) {
        return fields.stream().map(field -> new RequestBody.Field(field.name(), fillText(field.text(), field.type()), field.file(), field.type()))
            .toList();
    }

    private String fillText(String text) {
        return PLACEHOLDER.matcher(text).replaceAll(found -> Matcher.quoteReplacement(find(found.group(1))));
    }

    /**
     * Between the quotes of a JSON text, a value with a quote or with a backslash has to be written as JSON wants it.
     */
    private String fillText(String text, String contentType) {
        if (!contentType.contains("json")) {
            return fillText(text);
        }
        final var result = new StringBuilder();
        final var matcher = PLACEHOLDER.matcher(text);
        var position = 0;
        var quoted = false;
        while (matcher.find()) {
            quoted ^= isQuoteOpened(text, position, matcher.start());
            final var value = find(matcher.group(1));
            result.append(text, position, matcher.start()).append(quoted ? Json.escape(value) : value);
            position = matcher.end();
        }
        return result.append(text, position, text.length()).toString();
    }

    /**
     * Whether a part of a JSON text has an odd number of quotes, without those after a backslash.
     */
    private static boolean isQuoteOpened(String text, int start, int end) {
        var odd = false;
        var position = start;
        while (position < end) {
            odd ^= text.charAt(position) == '"';
            position += text.charAt(position) == '\\' ? 2 : 1;
        }
        return odd;
    }

    private String find(String name) {
        final var value = values.get(name);
        if (value == null) {
            missing.add(name);
            return "";
        }
        return value;
    }

}
