package org.apiexplorer.http;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.ApiException;
import org.apiexplorer.json.Json;
import tools.jackson.databind.JsonNode;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;

/**
 * Sends the requests.
 */
@RequiredArgsConstructor
public class HttpExecutor {

    /** How a PDF begins. Unlike the other binary files, it may look like a text for a long time. */
    private static final byte[] PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern CHARSET = Pattern.compile("charset=\"?([^\\s;\"]+)");
    /** A larger body would leave no memory for what is made from it. */
    private static final long MAX_BODY = Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 6);

    private static final int LARGE_BODY = 1_000_000;

    private final HttpClients clients;

    /**
     * Sends a request and waits for the whole answer. An interrupt of the thread cancels it. A big answer is read so that it
     * takes as little memory as possible.
     */
    public ApiResponse send(ApiRequest request) throws InterruptedException {
        return send(request, true);
    }

    private ApiResponse send(ApiRequest request, boolean saveMemory) throws InterruptedException {
        try {
            final var prepared = prepare(request);
            final var client = clients.forRequests();
            final var start = System.nanoTime();
            final var response = client.send(prepared, HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), MAX_BODY));
            return read(response, Duration.ofNanos(System.nanoTime() - start), saveMemory);
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException(explain(exception, request), exception);
        }
    }

    /**
     * Sends several requests at the same time, to compare their answers. The first failure is the failure of all of them.
     */
    public List<ApiResponse> sendAll(List<ApiRequest> requests) throws InterruptedException {
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            final var answers = threads.invokeAll(requests.stream().map(request -> (Callable<ApiResponse>) () -> send(request, false)).toList());
            final var responses = new ArrayList<ApiResponse>();
            for (final var answer : answers) {
                responses.add(answer.get());
            }
            return responses;
        } catch (ExecutionException exception) {
            throw exception.getCause() instanceof ApiException cause ? cause : new IllegalStateException(exception.getCause());
        }
    }

    private static HttpRequest prepare(ApiRequest request) throws IOException {
        final var builder = HttpRequest.newBuilder(request.uri());
        request.headers().forEach(header -> builder.header(header.name(), header.value()));
        final var hasContentType = request.headers().stream().anyMatch(header -> "Content-Type".equalsIgnoreCase(header.name()));
        final var body = request.body();
        var contentType = body.contentType();
        final var publisher = switch (body) {
            case RequestBody.None _ -> BodyPublishers.noBody();
            case RequestBody.Text text -> BodyPublishers.ofString(text.text());
            case RequestBody.File file -> BodyPublishers.ofFile(file.path());
            case RequestBody.Form form when form.isMultipart() -> {
                final var boundary = "----ApiExplorer" + UUID.randomUUID().toString().replace("-", "");
                contentType += "; boundary=" + boundary;
                yield FormEncoder.encodeMultipart(form.fields(), boundary);
            }
            case RequestBody.Form form -> BodyPublishers.ofString(FormEncoder.encodeQuery(form.fields()));
        };
        if (!contentType.isEmpty() && !hasContentType) {
            builder.header("Content-Type", contentType);
        }
        return builder.method(request.method(), publisher).build();
    }

    private static ApiResponse read(HttpResponse<byte[]> response, Duration duration, boolean saveMemory) {
        final var headers = response.headers().map().entrySet().stream()
            .flatMap(entry -> entry.getValue().stream().map(value -> new Header(entry.getKey(), value)))
            .toList();
        final var binary = new ApiResponse(response.statusCode(), headers, response.body(), "", null, duration);
        if (isBinary(binary)) {
            return binary;
        }
        final var charset = charset(binary.contentType());
        final var body = response.body();
        final var indexed = saveMemory && body.length >= LARGE_BODY;
        final var fromBytes = !StandardCharsets.UTF_8.equals(charset) ? Optional.<JsonNode>empty() : indexed ? Json.parseIndexed(body) : Json.parse(body);
        if (fromBytes.isPresent()) {
            return new ApiResponse(response.statusCode(), headers, response.body(), "", fromBytes.get(), duration);
        }
        final var text = new String(response.body(), charset);
        final var json = Json.parse(text);
        return new ApiResponse(response.statusCode(), headers, response.body(), json.isPresent() ? "" : text, json.orElse(null), duration);
    }

    private static boolean isBinary(ApiResponse response) {
        final var body = response.body();
        if (response.isImage() || body.length > PDF.length && Arrays.equals(body, 0, PDF.length, PDF, 0, PDF.length)) {
            return true;
        }
        for (int i = 0; i < Math.min(body.length, 1000); i++) {
            if (body[i] == 0) {
                return true;
            }
        }
        return false;
    }

    private static Charset charset(String contentType) {
        final var matcher = CHARSET.matcher(contentType);
        try {
            return matcher.find() ? Charset.forName(matcher.group(1)) : StandardCharsets.UTF_8;
        } catch (IllegalArgumentException ignored) {
            // Not a charset known by Java
            return StandardCharsets.UTF_8;
        }
    }

    private static String explain(Exception exception, ApiRequest request) {
        final var server = request.uri().getAuthority();
        return switch (exception) {
            case HttpConnectTimeoutException _ -> "No answer from " + server + ": the connection timed out.";
            case ConnectException found when found.getCause() instanceof UnknownHostException -> "The host of " + server + " is not known.";
            case ConnectException _ -> "Could not connect to " + server + ". Is the server started?";
            case SSLException _ -> "The secure connection to " + server + " failed: " + exception.getMessage()
                + "\nFor a test server with its own certificate, see Settings, Trust all certificates.";
            case IOException found when String.valueOf(found.getMessage()).contains("exceeds capacity") -> "The response has more than " + MAX_BODY / 1_000_000
                + " MB, which do not fit in the memory of the application. Ask for less data, or start it with more memory (-Xmx).";
            case FileNotFoundException _ -> "The file does not exist: " + String.valueOf(exception.getMessage()).replaceFirst(" not found$", "");
            default -> exception.getMessage() == null ? exception.toString() : exception.getMessage();
        };
    }

}
