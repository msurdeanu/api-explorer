package org.apiexplorer.openapi;

/**
 * Where a value goes in a request.
 */
public enum Place {
    PATH,
    QUERY,
    HEADER,
    COOKIE,
    /** A field of a form sent as the body. */
    FORM
}
