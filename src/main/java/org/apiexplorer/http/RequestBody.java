package org.apiexplorer.http;

import java.nio.file.Path;
import java.util.List;

/**
 * The body of a request, as the user has filled it in.
 */
public sealed interface RequestBody {

    /** The value of the {@code Content-Type} header, or an empty text when there is no body. */
    String contentType();

    record None() implements RequestBody {

        @Override
        public String contentType() {
            return "";
        }

    }

    record Text(String contentType, String text) implements RequestBody {
    }

    record File(String contentType, Path path) implements RequestBody {
    }

    /**
     * A form, either a multipart one or one encoded as a query.
     */
    record Form(String contentType, List<Field> fields) implements RequestBody {

        public boolean isMultipart() {
            return contentType.startsWith("multipart/");
        }

    }

    /**
     * A field of a form.
     *
     * @param file the file to send, or null when the field is a text
     * @param type the content type of the text, or an empty text
     */
    record Field(String name, String text, Path file, String type) {
    }

}
