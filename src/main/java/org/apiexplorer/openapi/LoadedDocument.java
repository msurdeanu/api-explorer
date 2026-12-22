package org.apiexplorer.openapi;

/**
 * A document which was just read.
 *
 * @param text as it was received. It is kept like this in a workspace, as JSON or YAML
 */
public record LoadedDocument(ApiDocument document, String text) {

    /**
     * The name of its file in a workspace.
     */
    public String fileName() {
        return OpenApiParser.isJson(text) ? "openapi.json" : "openapi.yaml";
    }

}
