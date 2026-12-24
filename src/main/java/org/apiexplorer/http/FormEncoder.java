package org.apiexplorer.http;

import java.io.FileNotFoundException;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Writes the two kinds of forms.
 */
final class FormEncoder {

    private FormEncoder() {
    }

    static String encodeQuery(List<RequestBody.Field> fields) {
        return fields.stream()
            .map(field -> URLEncoder.encode(field.name(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(field.text(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
    }

    /**
     * The files are read only while they are sent, because they may be larger than the memory.
     */
    static BodyPublisher encodeMultipart(List<RequestBody.Field> fields, String boundary) throws FileNotFoundException {
        final var parts = new ArrayList<BodyPublisher>();
        final var text = new StringBuilder();
        for (final var field : fields) {
            text.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"").append(quote(field.name())).append('"');
            if (field.file() == null) {
                text.append(field.type().isEmpty() ? "" : "\r\nContent-Type: " + field.type()).append("\r\n\r\n").append(field.text());
            } else {
                final var name = field.file().getFileName().toString();
                final var type = URLConnection.guessContentTypeFromName(name);
                text.append("; filename=\"").append(quote(name)).append("\"\r\nContent-Type: ").append(type == null ? "application/octet-stream" : type)
                    .append("\r\n\r\n");
                parts.add(BodyPublishers.ofString(text.toString()));
                parts.add(BodyPublishers.ofFile(field.file()));
                text.setLength(0);
            }
            text.append("\r\n");
        }
        parts.add(BodyPublishers.ofString(text + "--" + boundary + "--\r\n"));
        return BodyPublishers.concat(parts.toArray(BodyPublisher[]::new));
    }

    /**
     * The way the browsers do it.
     */
    private static String quote(String text) {
        return text.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A");
    }

}
