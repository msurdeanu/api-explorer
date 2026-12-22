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
        parts.add("curl -X " + request.method() + " " + quote(request.uri().toString()));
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
            return "-F " + quote(field.name() + "=@" + field.file());
        }
        return field.type().isEmpty()
            ? "--form-string " + quote(field.name() + "=" + field.text())
            : "-F " + quote(field.name() + "=" + field.text() + ";type=" + field.type());
    }

    private static String quote(String text) {
        return "'" + text.replace("'", "'\\''") + "'";
    }

}
