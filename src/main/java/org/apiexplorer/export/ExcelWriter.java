package org.apiexplorer.export;

import org.apiexplorer.domain.ApiException;
import tools.jackson.databind.JsonNode;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a table as a workbook of Excel with a single sheet. Such a file is an archive with a few XML files, which are
 * written row by row, so a big table takes no more memory. A text stays a text, even when it looks like a formula.
 */
final class ExcelWriter {

    static final int MAX_ROWS = 1_048_576;
    static final int MAX_TEXT = 32_767;

    /** Excel keeps only this many digits of a number. */
    private static final int MAX_DIGITS = 15;
    private static final int MAX_EXPONENT = 300;
    private static final int WIDTH_SAMPLE = 100;
    private static final int MAX_WIDTH = 60;
    private static final int LETTERS = 26;
    /** The first of the last two codes, which are not characters. */
    private static final int NOT_A_CHARACTER = 0xFFFE;
    /** What Excel would read as the code of a character. */
    private static final Pattern CODE = Pattern.compile("_(?=x[0-9A-Fa-f]{4}_)");

    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String RELATIONS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PACKAGE = "http://schemas.openxmlformats.org/package/2006/";
    private static final String TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.";
    private static final int TITLE_STYLE = 1;
    /** Shows all the digits of a whole number, such as a long id. */
    private static final int INTEGER_STYLE = 2;

    private static final String CONTENT_TYPES = HEAD + "<Types xmlns=\"" + PACKAGE + "content-types\">"
        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
        + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + TYPE + "sheet.main+xml\"/>"
        + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + TYPE + "worksheet+xml\"/>"
        + "<Override PartName=\"/xl/styles.xml\" ContentType=\"" + TYPE + "styles+xml\"/></Types>";
    private static final String ROOT_RELATIONS = HEAD + "<Relationships xmlns=\"" + PACKAGE + "relationships\">"
        + "<Relationship Id=\"rId1\" Type=\"" + RELATIONS + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>";
    private static final String WORKBOOK = HEAD + "<workbook xmlns=\"" + MAIN + "\" xmlns:r=\"" + RELATIONS + "\">"
        + "<sheets><sheet name=\"Response\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";
    private static final String WORKBOOK_RELATIONS = HEAD + "<Relationships xmlns=\"" + PACKAGE + "relationships\">"
        + "<Relationship Id=\"rId1\" Type=\"" + RELATIONS + "/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
        + "<Relationship Id=\"rId2\" Type=\"" + RELATIONS + "/styles\" Target=\"styles.xml\"/></Relationships>";
    private static final String STYLES = HEAD + "<styleSheet xmlns=\"" + MAIN + "\">"
        + "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
        + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
        + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
        + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
        + "<cellXfs count=\"3\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
        + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
        + "<xf numFmtId=\"1\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>";

    private final Writer out;
    private final List<String> columns;
    private int cut;

    private ExcelWriter(Writer out, int columnCount) {
        this.out = out;
        columns = IntStream.range(0, columnCount).mapToObj(ExcelWriter::nameOf).toList();
    }

    /**
     * @return how many values were cut, because they are longer than Excel allows
     */
    static int write(ExportTable table, OutputStream target) throws IOException {
        if (table.rows().size() >= MAX_ROWS) {
            throw new ApiException("Excel takes at most " + (MAX_ROWS - 1) + " rows, and the table has " + table.rows().size()
                + ". Filter it, or save it as CSV.");
        }
        final var archive = new ZipOutputStream(target, StandardCharsets.UTF_8);
        final var out = new BufferedWriter(new OutputStreamWriter(archive, StandardCharsets.UTF_8));
        writeEntry(archive, out, "[Content_Types].xml", CONTENT_TYPES);
        writeEntry(archive, out, "_rels/.rels", ROOT_RELATIONS);
        writeEntry(archive, out, "xl/workbook.xml", WORKBOOK);
        writeEntry(archive, out, "xl/_rels/workbook.xml.rels", WORKBOOK_RELATIONS);
        writeEntry(archive, out, "xl/styles.xml", STYLES);
        archive.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
        final var sheet = new ExcelWriter(out, table.titles().size());
        sheet.writeSheet(table);
        out.flush();
        archive.closeEntry();
        archive.finish();
        return sheet.cut;
    }

    private static void writeEntry(ZipOutputStream archive, Writer out, String name, String content) throws IOException {
        archive.putNextEntry(new ZipEntry(name));
        out.write(content);
        out.flush();
        archive.closeEntry();
    }

    private void writeSheet(ExportTable table) throws IOException {
        out.write(HEAD + "<worksheet xmlns=\"" + MAIN + "\"><sheetViews><sheetView workbookViewId=\"0\">"
            + "<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
        if (!columns.isEmpty()) {
            writeWidths(table);
        }
        out.write("<sheetData><row r=\"1\">");
        for (int i = 0; i < columns.size(); i++) {
            writeText(columns.get(i) + 1, table.titles().get(i), TITLE_STYLE);
        }
        out.write("</row>");
        var number = 1;
        for (final var row : table.rows()) {
            number++;
            out.write("<row r=\"" + number + "\">");
            final var cells = table.cells().apply(row);
            for (int i = 0; i < columns.size(); i++) {
                writeCell(columns.get(i) + number, cells.get(i));
            }
            out.write("</row>");
        }
        out.write("</sheetData>");
        if (!columns.isEmpty()) {
            out.write("<autoFilter ref=\"A1:" + columns.getLast() + number + "\"/>");
        }
        out.write("</worksheet>");
    }

    private void writeWidths(ExportTable table) throws IOException {
        final var sample = table.rows().stream().limit(WIDTH_SAMPLE).map(table.cells()).toList();
        out.write("<cols>");
        for (int i = 0; i < columns.size(); i++) {
            final var index = i;
            final var longest = sample.stream().mapToInt(cells -> ExportTable.textOf(cells.get(index)).length()).max().orElse(0);
            // Besides the title there is the arrow of the filter
            final var width = Math.min(MAX_WIDTH, Math.max(longest, table.titles().get(i).length() + 2) + 2);
            out.write("<col min=\"" + (i + 1) + "\" max=\"" + (i + 1) + "\" width=\"" + width + "\" customWidth=\"1\"/>");
        }
        out.write("</cols>");
    }

    private void writeCell(String place, JsonNode value) throws IOException {
        if (value != null && value.isBoolean()) {
            out.write("<c r=\"" + place + "\" t=\"b\"><v>" + (value.asBoolean() ? 1 : 0) + "</v></c>");
        } else if (value != null && value.isNumber() && isExact(value)) {
            out.write("<c r=\"" + place + "\"" + (value.isIntegralNumber() ? " s=\"" + INTEGER_STYLE + "\"" : "") + "><v>" + value.decimalValue() + "</v></c>");
        } else {
            final var text = ExportTable.textOf(value);
            if (!text.isEmpty()) {
                writeText(place, text, 0);
            }
        }
    }

    /**
     * Whether Excel can keep the number as it is. It would change the last digits of a long one, which is usually an id.
     */
    private static boolean isExact(JsonNode value) {
        final var number = value.decimalValue().stripTrailingZeros();
        return number.precision() <= MAX_DIGITS && Math.abs((long) number.scale()) < MAX_EXPONENT;
    }

    private void writeText(String place, String text, int style) throws IOException {
        out.write("<c r=\"" + place + "\" t=\"inlineStr\"" + (style == 0 ? "" : " s=\"" + style + "\"") + "><is><t xml:space=\"preserve\">");
        writeEscaped(shorten(text));
        out.write("</t></is></c>");
    }

    private String shorten(String text) {
        if (text.length() <= MAX_TEXT) {
            return text;
        }
        cut++;
        final var end = MAX_TEXT - 1;
        return text.substring(0, Character.isHighSurrogate(text.charAt(end - 1)) ? end - 1 : end) + "…";
    }

    private void writeEscaped(String text) throws IOException {
        final var safe = text.contains("_x") ? CODE.matcher(text).replaceAll("_x005F_") : text;
        for (int i = 0; i < safe.length(); i++) {
            final var letter = safe.charAt(i);
            switch (letter) {
                case '&' -> out.write("&amp;");
                case '<' -> out.write("&lt;");
                case '>' -> out.write("&gt;");
                case '\r' -> out.write("&#13;");
                default -> out.write(isAllowed(safe, i) ? letter : '�');
            }
        }
    }

    /**
     * Whether XML may have this character in it.
     */
    private static boolean isAllowed(String text, int index) {
        final var letter = text.charAt(index);
        if (Character.isHighSurrogate(letter)) {
            return index + 1 < text.length() && Character.isLowSurrogate(text.charAt(index + 1));
        }
        if (Character.isLowSurrogate(letter)) {
            return index > 0 && Character.isHighSurrogate(text.charAt(index - 1));
        }
        return letter >= ' ' && letter < NOT_A_CHARACTER || letter == '\t' || letter == '\n';
    }

    /**
     * The name of a column: A, B, …, Z, AA, AB and so on.
     */
    private static String nameOf(int index) {
        final var last = String.valueOf((char) ('A' + index % LETTERS));
        return index < LETTERS ? last : nameOf(index / LETTERS - 1) + last;
    }

}
