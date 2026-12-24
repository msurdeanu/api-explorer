package org.apiexplorer.domain;

/**
 * Values which can be filled in again in the form of an endpoint, such as those of a test client.
 *
 * @param id       the name of its file, without the extension. It stays the same when they are renamed, and it is empty until
 *                 they are saved
 * @param endpoint the method and the path of the endpoint, such as {@code GET /orders/{id}}
 */
public record SavedValues(String id, String name, String endpoint, RequestValues values) {

    public SavedValues withId(String newId) {
        return new SavedValues(newId, name, endpoint, values);
    }

    public SavedValues withName(String newName) {
        return new SavedValues(id, newName, endpoint, values);
    }

}
