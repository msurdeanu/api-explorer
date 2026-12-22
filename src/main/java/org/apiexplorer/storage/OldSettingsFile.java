package org.apiexplorer.storage;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The file {@code settings.ini}, where the settings were kept before {@code settings.yaml}. It is only read, once.
 */
public class OldSettingsFile {

    private static final Pattern ESCAPED = Pattern.compile("\\\\([n\\\\])");

    private final Path file;

    public OldSettingsFile(DataDirectory dataDirectory) {
        file = dataDirectory.resolve("settings.ini");
    }

    public Optional<String> read(String section, String key) {
        return Optional.ofNullable(readAll().get(section + "." + key));
    }

    private Map<String, String> readAll() {
        final var values = new HashMap<String, String>();
        final var text = TextFiles.read(file);
        var section = "";
        for (final var line : text == null ? new String[0] : text.replace("\uFEFF", "").split("\\R")) {
            final var separator = line.indexOf('=');
            if (line.strip().startsWith("[")) {
                section = line.strip().replaceAll("^\\[|]$", "").toLowerCase(Locale.ROOT);
            } else if (separator > 0 && !line.strip().startsWith(";")) {
                final var key = line.substring(0, separator).strip().toLowerCase(Locale.ROOT);
                values.putIfAbsent(section + "." + key, unescape(line.substring(separator + 1).strip()));
            }
        }
        return values;
    }

    private static String unescape(String value) {
        return ESCAPED.matcher(value).replaceAll(found -> "n".equals(found.group(1)) ? "\n" : Matcher.quoteReplacement("\\"));
    }

}
