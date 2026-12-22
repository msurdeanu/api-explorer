package org.apiexplorer.openapi;

import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * The body of a request. When the document has several formats for it, this is JSON.
 *
 * @param example the example written in the document, or a missing node
 * @param fields  the fields, when the format is a form
 */
public record BodyContent(String contentType, JsonNode schema, JsonNode example, List<Parameter> fields) {

    public boolean isForm() {
        return isMultipart() || contentType.startsWith("application/x-www-form-urlencoded");
    }

    public boolean isMultipart() {
        return contentType.startsWith("multipart/");
    }

    public boolean isJson() {
        return contentType.contains("json") || "*/*".equals(contentType);
    }

    public boolean isBinary() {
        return contentType.startsWith("application/octet-stream") || contentType.startsWith("image/")
            || contentType.startsWith("application/pdf") || contentType.startsWith("application/zip");
    }

}
