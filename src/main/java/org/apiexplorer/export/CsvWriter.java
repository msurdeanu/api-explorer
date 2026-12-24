package org.apiexplorer.export;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Writes a table as text, with commas between the values.
 */
final class CsvWriter {

    /** Without it, Excel does not read the text as UTF-8. */
    private static final char BYTE_ORDER_MARK = '\uFEFF';
    private static final Pattern QUOTED = Pattern.compile("[\",\r\n]|^\\s|\\s$");
    /** What a spreadsheet would run as a formula, and may come from anybody who writes in the data. */
    private static final Pattern FORMULA = Pattern.compile("^[=@\t\r]|^[+-](?![\\d\\s().,/-]*$)");

    private CsvWriter() {
    }

    static void write(ExportTable table, OutputStream target) throws IOException {
        final var out = new BufferedWriter(new OutputStreamWriter(target, StandardCharsets.UTF_8));
        out.write(BYTE_ORDER_MARK);
        writeLine(out, table.titles().stream().map(CsvWriter::disarm).toList());
        for (final var row : table.rows()) {
            writeLine(out, table.cells().apply(row).stream()
                .map(value -> value != null && value.isNumber() ? value.asString() : disarm(ExportTable.textOf(value))).toList());
        }
        out.flush();
    }

    private static void writeLine(Writer out, List<String> texts) throws IOException {
        for (int i = 0; i < texts.size(); i++) {
            if (i > 0) {
                out.write(',');
            }
            final var text = texts.get(i);
            out.write(QUOTED.matcher(text).find() ? "\"" + text.replace("\"", "\"\"") + "\"" : text);
        }
        out.write("\r\n");
    }

    private static String disarm(String text) {
        return FORMULA.matcher(text).find() ? "'" + text : text;
    }

}
