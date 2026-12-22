package org.apiexplorer.openapi;

import java.util.List;

/**
 * What the application needs from a Swagger or OpenAPI document.
 *
 * @param source the address or the file it was read from
 */
public record ApiDocument(String source, String title, String version, List<String> servers, List<Operation> operations,
                          List<SecurityScheme> securitySchemes, Schemas schemas) {
}
