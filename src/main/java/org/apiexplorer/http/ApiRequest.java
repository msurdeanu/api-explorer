package org.apiexplorer.http;

import java.net.URI;
import java.util.List;

/**
 * A request ready to be sent.
 */
public record ApiRequest(String method, URI uri, List<Header> headers, RequestBody body) {
}
