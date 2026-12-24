package org.apiexplorer.openapi;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.Api;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.http.HttpClients;
import org.apiexplorer.http.WebAddress;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

/**
 * Reads a document from a web address or from a file.
 */
@RequiredArgsConstructor
public class DocumentLoader {

    /** Where the usual frameworks publish the document, next to their Swagger UI page. */
    private static final List<String> USUAL_PATHS = List.of("/v3/api-docs", "/v2/api-docs", "/openapi.json", "/swagger.json",
        "/swagger/v1/swagger.json", "/q/openapi", "/api-docs");

    private final HttpClients clients;
    private final OpenApiParser parser;

    /**
     * Reads the document, which may also be given by the address of its Swagger UI page.
     */
    public LoadedDocument load(String source) throws InterruptedException {
        if (!Api.isRemote(source)) {
            return parse(source, readFile(source), null);
        }
        final var location = WebAddress.parse(source);
        final var response = get(location);
        if (response.statusCode() != 200) {
            throw new ApiException("The server answered with the status " + response.statusCode() + " for " + source);
        }
        if (!isPage(response.body())) {
            return parse(source, response.body(), response.uri());
        }
        final var server = location.getScheme() + "://" + location.getRawAuthority();
        final var folder = server + location.getRawPath().replaceFirst("(?i)/(swagger|docs|redoc|index\\.html).*$", "").replaceFirst("/+$", "");
        for (final var root : Stream.of(folder, server).distinct().toList()) {
            for (final var path : USUAL_PATHS) {
                final var candidate = get(WebAddress.parse(root + path));
                if (candidate.statusCode() == 200 && !isPage(candidate.body())) {
                    return parse(root + path, candidate.body(), candidate.uri());
                }
            }
        }
        throw new ApiException("This is a web page, and no document was found next to it. Enter the address of the JSON or YAML document.");
    }

    /**
     * Reads a document whose text is already here.
     *
     * @param location the web address it came from, or null for a file
     */
    public LoadedDocument parse(String source, String text, URI location) {
        return new LoadedDocument(parser.parse(source, text, location), text);
    }

    private HttpResponse<String> get(URI uri) throws InterruptedException {
        try {
            final var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json, application/yaml, */*;q=0.8").build();
            return clients.forDocuments().send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException exception) {
            final var reason = exception.getMessage() == null ? "Is the server started?" : exception.getMessage();
            throw new ApiException("Could not read " + uri + ". " + reason, exception);
        }
    }

    private static boolean isPage(String body) {
        return body.stripLeading().startsWith("<");
    }

    private static String readFile(String source) {
        try {
            return Files.readString(Path.of(source));
        } catch (IOException | InvalidPathException exception) {
            throw new ApiException("The file could not be read: " + source, exception);
        }
    }

}
