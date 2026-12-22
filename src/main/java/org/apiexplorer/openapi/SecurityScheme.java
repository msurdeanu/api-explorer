package org.apiexplorer.openapi;

import org.apiexplorer.domain.OAuthLogin;

import java.util.List;

/**
 * A way to tell the API who calls it.
 *
 * @param place         where an API key goes
 * @param parameterName the name an API key is sent under
 * @param logins        what the document says about how to obtain an OAuth 2 token: the addresses, and all the scopes
 */
public record SecurityScheme(String name, Kind kind, Place place, String parameterName, String description, List<OAuthLogin> logins) {

    public SecurityScheme(String name, Kind kind, Place place, String parameterName, String description) {
        this(name, kind, place, parameterName, description, List.of());
    }

    public enum Kind {
        /** Also OAuth 2 and OpenID Connect. */
        BEARER,
        BASIC,
        API_KEY
    }

}
