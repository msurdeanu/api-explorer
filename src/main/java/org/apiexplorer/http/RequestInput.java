package org.apiexplorer.http;

import org.apiexplorer.openapi.Parameter;

import java.util.List;
import java.util.Map;

/**
 * What the user has filled in for an endpoint.
 *
 * @param values      the parameters which have a value
 * @param headers     the headers written by hand, which win over all the others
 * @param credentials the secrets, by the name of their security scheme. A basic one is {@code user:password}
 */
public record RequestInput(String server, Map<Parameter, List<String>> values, RequestBody body, List<Header> headers,
                           Map<String, String> credentials) {
}
