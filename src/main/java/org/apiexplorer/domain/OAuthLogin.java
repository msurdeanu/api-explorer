package org.apiexplorer.domain;

/**
 * How to obtain an OAuth 2 token. A field which does not count for the flow, or which was left empty, is an empty text.
 *
 * @param tokenUrl         where the token comes from. It may also be the address of an OpenID Connect configuration, which
 *                         ends with {@link #DISCOVERY}
 * @param authorizationUrl the page where the user logs in
 * @param redirectUrl      where the browser comes back after that, on this computer
 * @param scope            the names of the scopes, separated by spaces
 */
public record OAuthLogin(Flow flow, String tokenUrl, String authorizationUrl, String redirectUrl, String clientId, String clientSecret,
                         String user, String password, String scope) {

    public static final String DISCOVERY = "/.well-known/openid-configuration";
    public static final String DEFAULT_REDIRECT = "http://localhost:8765/callback";

    public OAuthLogin {
        tokenUrl = strip(tokenUrl);
        authorizationUrl = strip(authorizationUrl);
        redirectUrl = strip(redirectUrl);
        clientId = strip(clientId);
        clientSecret = strip(clientSecret);
        user = strip(user);
        password = password == null ? "" : password;
        scope = strip(scope);
    }

    private static String strip(String text) {
        return text == null ? "" : text.strip();
    }

    @Override
    public String toString() {
        // The secrets must not reach the log
        return "OAuthLogin[" + flow + ", " + tokenUrl + "]";
    }

    public enum Flow {
        /** The application logs in as itself. */
        CLIENT_CREDENTIALS,
        /** The user logs in on the page of the login server: the authorization code flow, with PKCE. */
        BROWSER,
        /** The application sends the password of the user. It is old, but still used on test servers. */
        PASSWORD
    }

}
