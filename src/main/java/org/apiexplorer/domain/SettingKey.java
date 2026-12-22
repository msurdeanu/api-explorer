package org.apiexplorer.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The settings of the application, by their place in {@code settings.yaml}. The secrets of an API are never among
 * them, see {@link EnvironmentSecrets}.
 */
@Getter
@RequiredArgsConstructor
public enum SettingKey {
    /** Whether the API used last is opened at start. */
    OPEN_LAST_DOCUMENT("documents", "open-last", "true"),

    /** Whether the body of a request is first shown as a form, and not as JSON. */
    BODY_AS_FORM("request", "body-as-form", "true"),

    /* The tabs of a response */
    TABLE_VIEW("views", "table", "true"),
    TREE_VIEW("views", "tree", "true"),
    RAW_VIEW("views", "raw", "true"),
    HEADERS_VIEW("views", "headers", "true"),
    REQUEST_VIEW("views", "request", "true"),

    /* How the table starts. The buttons above it still change it for a single response */
    TABLE_OUTLINE("table", "model-outline", "true"),
    TABLE_DETAILS("table", "details", "true"),
    TABLE_GROUP_COLUMNS("table", "group-columns", "true"),
    TABLE_HIDE_EMPTY_COLUMNS("table", "hide-empty-columns", "true"),

    /** Whether the responses of the other endpoints stay in memory while there is room for them. */
    KEEP_RESPONSES("memory", "keep-responses", "true"),

    PROXY("network", "proxy", ""),
    TRUST_ALL_CERTIFICATES("network", "trust-all-certificates", "false"),
    /** The names of the properties left out of a comparison, separated by commas. */
    IGNORED_FIELDS("comparison", "ignored-fields", ""),
    THEME("appearance", "theme", "LIGHT"),
    /** Whether the response is next to the request, and not under it. */
    RESPONSE_ON_THE_RIGHT("appearance", "response-on-the-right", "false");

    private final String section;
    private final String key;
    private final String defaultValue;
}
