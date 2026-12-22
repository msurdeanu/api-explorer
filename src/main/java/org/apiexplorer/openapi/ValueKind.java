package org.apiexplorer.openapi;

public enum ValueKind {
    SINGLE,
    LIST,
    FILE,
    FILE_LIST,
    /** An object, sent as its JSON text. */
    JSON
}
