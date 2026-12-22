package org.apiexplorer.http;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An answer of the API.
 *
 * @param text the body as a text, or an empty text when it is JSON, an image or another binary file
 * @param json the body when it is JSON, else null
 */
public record ApiResponse(int status, List<Header> headers, byte[] body, String text, JsonNode json, Duration duration) {

    private static final Map<Integer, String> STATUS_NAMES = Map.ofEntries(
        Map.entry(200, "OK"), Map.entry(201, "Created"), Map.entry(202, "Accepted"), Map.entry(204, "No Content"),
        Map.entry(206, "Partial Content"), Map.entry(301, "Moved Permanently"), Map.entry(302, "Found"), Map.entry(303, "See Other"),
        Map.entry(304, "Not Modified"), Map.entry(307, "Temporary Redirect"), Map.entry(308, "Permanent Redirect"),
        Map.entry(400, "Bad Request"), Map.entry(401, "Unauthorized"), Map.entry(403, "Forbidden"), Map.entry(404, "Not Found"),
        Map.entry(405, "Method Not Allowed"), Map.entry(406, "Not Acceptable"), Map.entry(408, "Request Timeout"), Map.entry(409, "Conflict"),
        Map.entry(410, "Gone"), Map.entry(413, "Content Too Large"), Map.entry(415, "Unsupported Media Type"),
        Map.entry(422, "Unprocessable Content"), Map.entry(429, "Too Many Requests"), Map.entry(500, "Internal Server Error"),
        Map.entry(501, "Not Implemented"), Map.entry(502, "Bad Gateway"), Map.entry(503, "Service Unavailable"), Map.entry(504, "Gateway Timeout"));

    /**
     * The code with its name, such as {@code 404 Not Found}.
     */
    public String statusText() {
        return (status + " " + STATUS_NAMES.getOrDefault(status, "")).strip();
    }

    public String header(String name) {
        return headers.stream().filter(header -> header.name().equalsIgnoreCase(name)).map(Header::value).findFirst().orElse("");
    }

    public String contentType() {
        return header("Content-Type").toLowerCase(Locale.ROOT);
    }

    /**
     * The body as a value which can be compared with another: a text becomes the list of its lines, and a binary file is
     * known by its digest.
     */
    public JsonNode comparableBody() {
        if (json != null) {
            return json;
        }
        final var nodes = JsonNodeFactory.instance;
        if (text.isEmpty()) {
            return nodes.stringNode(body.length == 0 ? "" : "Binary file, " + body.length + " bytes, SHA-256 " + digest());
        }
        final var lines = nodes.arrayNode();
        text.lines().forEach(lines::add);
        return lines;
    }

    public boolean isImage() {
        return contentType().startsWith("image/") && !contentType().contains("svg");
    }

    private String digest() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java has SHA-256", exception);
        }
    }

}
