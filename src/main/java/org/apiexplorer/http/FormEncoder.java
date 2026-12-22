package org.apiexplorer.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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

    static byte[] encodeMultipart(List<RequestBody.Field> fields, String boundary) throws IOException {
        final var out = new ByteArrayOutputStream();
        for (final var field : fields) {
            write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + quote(field.name()) + "\"");
            if (field.file() == null) {
                write(out, (field.type().isEmpty() ? "" : "\r\nContent-Type: " + field.type()) + "\r\n\r\n" + field.text());
            } else {
                final var name = field.file().getFileName().toString();
                final var type = URLConnection.guessContentTypeFromName(name);
                write(out, "; filename=\"" + quote(name) + "\"\r\nContent-Type: " + (type == null ? "application/octet-stream" : type) + "\r\n\r\n");
                Files.copy(field.file(), out);
            }
            write(out, "\r\n");
        }
        write(out, "--" + boundary + "--\r\n");
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The way the browsers do it.
     */
    private static String quote(String text) {
        return text.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A");
    }

}
