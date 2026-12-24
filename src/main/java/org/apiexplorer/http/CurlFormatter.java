package org.apiexplorer.http;

import java.util.ArrayList;
import java.util.List;

/**
 * Writes a request as a command for {@code curl}, with the quotes of a Unix shell (Git Bash on Windows).
 */
public final class CurlFormatter {

    private CurlFormatter() {
    }

    public static String format(ApiRequest request) {
        final var parts = new ArrayList<String>();
        // With -X HEAD, curl waits for a body which does not come
        final var headOnly = "HEAD".equals(request.method()) && request.body() instanceof RequestBody.None;
        parts.add("curl " + (headOnly ? "--head " : "-X " + request.method() + " ") + quote(request.uri().toString()));
        request.headers().forEach(header -> parts.add("-H " + quote(header.name() + ": " + header.value())));
        final var hasContentType = request.headers().stream().anyMatch(header -> "Content-Type".equalsIgnoreCase(header.name()));
        final var body = request.body();
        final var multipart = body instanceof RequestBody.Form form && form.isMultipart();
        // For a multipart form, curl writes the header itself, because it chooses the boundary
        if (!body.contentType().isEmpty() && !hasContentType && !multipart) {
            parts.add("-H " + quote("Content-Type: " + body.contentType()));
        }
        parts.addAll(formatBody(body));
        return String.join(" \\\n  ", parts);
    }

    private static List<String> formatBody(RequestBody body) {
        return switch (body) {
            case RequestBody.None _ -> List.of();
            case RequestBody.Text text -> List.of("--data-raw " + quote(text.text()));
            case RequestBody.File file -> List.of("--data-binary " + quote("@" + file.path()));
            case RequestBody.Form form when form.isMultipart() -> form.fields().stream().map(CurlFormatter::formatField).toList();
            case RequestBody.Form form -> List.of("--data-raw " + quote(FormEncoder.encodeQuery(form.fields())));
        };
    }

    private static String formatField(RequestBody.Field field) {
        if (field.file() != null) {
            return "-F " + quote(field.name() + "=@" + quoteValue(field.file().toString()));
        }
        return field.type().isEmpty()
            ? "--form-string " + quote(field.name() + "=" + field.text())
            : "-F " + quote(field.name() + "=" + quoteValue(field.text()) + ";type=" + field.type());
    }

    /**
     * For curl, a semicolon or a comma ends a value which is not between quotes.
     */
    private static String quoteValue(String text) {
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private static String quote(String text) {
        return "'" + text.replace("'", "'\\''") + "'";
    }

}
