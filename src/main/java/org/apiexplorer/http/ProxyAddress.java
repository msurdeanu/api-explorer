package org.apiexplorer.http;

import org.apiexplorer.domain.ApiException;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The address of a web proxy, without a user and a password.
 */
public record ProxyAddress(String host, int port) {

    private static final Pattern ADDRESS = Pattern.compile("(?:http://)?([a-z0-9]([a-z0-9._-]*[a-z0-9])?):(\\d{1,5})/?");
    private static final int MAX_PORT = 65_535;

    /**
     * Reads {@code proxy.company.com:8080}, with or without {@code http://} before it.
     */
    public static ProxyAddress parse(String input) {
        final var matcher = ADDRESS.matcher(input.strip().toLowerCase(Locale.ROOT));
        if (!matcher.matches() || Integer.parseInt(matcher.group(3)) > MAX_PORT) {
            throw new ApiException("Enter the proxy with its port, such as http://proxy.company.com:8080");
        }
        return new ProxyAddress(matcher.group(1), Integer.parseInt(matcher.group(3)));
    }

    @Override
    public String toString() {
        return "http://" + host + ":" + port;
    }

}
