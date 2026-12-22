package org.apiexplorer.openapi;

import java.util.List;

/**
 * A value the user fills in, either a parameter or a field of a form.
 *
 * @param type      how the type is shown to the user
 * @param options   the values allowed by the document, or none when anything goes
 * @param example   an example or the default value, or an empty text
 * @param separator what is put between the values of a list, or an empty text when the name is repeated for each value
 */
public record Parameter(String name, Place place, ValueKind kind, String type, boolean required, String description,
                        List<String> options, String example, String separator) {
}
