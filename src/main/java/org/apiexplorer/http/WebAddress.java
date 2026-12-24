package org.apiexplorer.http;

import org.apiexplorer.domain.ApiException;

import java.net.URI;

/**
 * Reads the addresses which are written by the user or by a document.
 */
public final class WebAddress {

    private WebAddress() {
    }

    /**
     * @throws ApiException when nothing can be sent there
     */
    public static URI parse(String address) {
        final URI uri;
        try {
            uri = URI.create(address);
        } catch (IllegalArgumentException exception) {
            throw new ApiException("Not a valid address: " + exception.getMessage(), exception);
        }
        if (uri.getHost() == null) {
            throw new ApiException("Not a valid address: " + address + "\nThe name of the server can have only letters, digits, dots and -. "
                + "For one with _, enter its IP address.");
        }
        return uri;
    }

}
