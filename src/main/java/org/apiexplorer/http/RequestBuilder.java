package org.apiexplorer.http;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.openapi.Operation;
import org.apiexplorer.openapi.Parameter;
import org.apiexplorer.openapi.Place;
import org.apiexplorer.openapi.SecurityScheme;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Makes a request from an endpoint and from what the user has filled in.
 */
public final class RequestBuilder {

    private final Operation operation;
    private final RequestInput input;
    private final List<String> query = new ArrayList<>();
    private final List<String> cookies = new ArrayList<>();
    private final List<Header> headers = new ArrayList<>();

    private RequestBuilder(Operation operation, RequestInput input) {
        this.operation = operation;
        this.input = input;
    }

    public static ApiRequest build(Operation operation, List<SecurityScheme> schemes, RequestInput input) {
        return new RequestBuilder(operation, input).build(schemes);
    }

    private ApiRequest build(List<SecurityScheme> schemes) {
        final var path = fillPath();
        headers.add(new Header("Accept", operation.accept()));
        input.values().forEach(this::addParameter);
        schemes.stream()
            .filter(scheme -> operation.security().contains(scheme.name()))
            .filter(scheme -> !input.credentials().getOrDefault(scheme.name(), "").isBlank())
            .forEach(scheme -> addCredentials(scheme, input.credentials().get(scheme.name())));
        if (!cookies.isEmpty()) {
            headers.add(new Header("Cookie", String.join("; ", cookies)));
        }
        input.headers().forEach(own -> headers.removeIf(header -> header.name().equalsIgnoreCase(own.name())));
        headers.addAll(input.headers());
        return new ApiRequest(operation.method(), createUri(path), List.copyOf(headers), input.body());
    }

    private String fillPath() {
        var path = operation.path();
        final var missing = new ArrayList<String>();
        for (final var parameter : operation.parameters()) {
            if (parameter.place() == Place.PATH) {
                final var values = input.values().getOrDefault(parameter, List.of());
                if (values.isEmpty()) {
                    missing.add(parameter.name());
                }
                path = path.replace("{" + parameter.name() + "}", join(parameter, values));
            }
        }
        if (!missing.isEmpty()) {
            throw new ApiException("Fill in what the path needs: " + String.join(", ", missing));
        }
        return path;
    }

    private URI createUri(String path) {
        final var server = input.server().strip().replaceAll("/+$", "");
        if (!server.matches("(?i)https?://.+")) {
            throw new ApiException("The address of the server must start with http:// or https://");
        }
        final var separator = path.contains("?") ? "&" : "?";
        return WebAddress.parse(server + path + (query.isEmpty() ? "" : separator + String.join("&", query)));
    }

    private void addParameter(Parameter parameter, List<String> values) {
        switch (parameter.place()) {
            case QUERY -> addToQuery(parameter, values);
            case HEADER -> {
                headers.removeIf(header -> header.name().equalsIgnoreCase(parameter.name()));
                headers.add(new Header(parameter.name(), String.join(",", values)));
            }
            case COOKIE -> cookies.add(parameter.name() + "=" + join(parameter, values));
            default -> {
                // Those of the path are already in it, and those of the form are in the body
            }
        }
    }

    private void addToQuery(Parameter parameter, List<String> values) {
        if (parameter.separator().isEmpty()) {
            values.forEach(value -> query.add(encode(parameter.name()) + "=" + encode(value)));
        } else {
            query.add(encode(parameter.name()) + "=" + join(parameter, values));
        }
    }

    private void addCredentials(SecurityScheme scheme, String secret) {
        switch (scheme.kind()) {
            case BASIC -> addMissing("Authorization", "Basic " + Base64.getEncoder().encodeToString(secret.getBytes(StandardCharsets.UTF_8)));
            case API_KEY -> addKey(scheme, secret.strip());
            default -> addMissing("Authorization", "Bearer " + secret.strip().replaceFirst("(?i)^bearer\\s+", ""));
        }
    }

    private void addKey(SecurityScheme scheme, String key) {
        switch (scheme.place()) {
            case QUERY -> query.add(encode(scheme.parameterName()) + "=" + encode(key));
            case COOKIE -> cookies.add(scheme.parameterName() + "=" + encode(key));
            default -> addMissing(scheme.parameterName(), key);
        }
    }

    /**
     * Most servers refuse a header which is there twice, for instance one filled in as a parameter and also in Authorize.
     */
    private void addMissing(String name, String value) {
        if (headers.stream().noneMatch(header -> header.name().equalsIgnoreCase(name))) {
            headers.add(new Header(name, value));
        }
    }

    private static String join(Parameter parameter, List<String> values) {
        // The comma has a meaning in an address, while the other separators have to be encoded
        final var separator = ",".equals(parameter.separator()) ? "," : encode(parameter.separator());
        return values.stream().map(RequestBuilder::encode).collect(Collectors.joining(separator));
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20").replace("%7E", "~");
    }

}
