package org.apiexplorer.export;

import org.apiexplorer.domain.ApiException;
import org.apiexplorer.json.Json;
import org.apiexplorer.json.JsonLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TableFileTest {

    @TempDir
    private Path directory;

    @Test
    void writesCsv() throws IOException {
        final var table = table(List.of("id", "name", "tags"), """
            [{"id": 1, "name": "Pop, \\"Ann\\"", "tags": ["a", "b"]}, {"id": -2.50, "name": null}, {"id": true, "name": "două\\nlinii", "tags": []}]""");

        final var file = write(table, "orders.csv");

        assertThat(Files.readString(file)).isEqualTo("\uFEFFid,name,tags\r\n"
            + "1,\"Pop, \"\"Ann\"\"\",\"[\"\"a\"\",\"\"b\"\"]\"\r\n-2.50,,\r\ntrue,\"două\nlinii\",[]\r\n");
    }

    @Test
    void doesNotLetASpreadsheetRunATextFromCsv() throws IOException {
        final var table = table(List.of("t"), """
            [{"t": "=HYPERLINK(\\"http://x\\")"}, {"t": "+cmd|' /C calc'!A0"}, {"t": "@SUM(A1)"}, {"t": "+40 740-123.456"}, {"t": "-"}, {"t": "a=b"}]""");

        assertThat(Files.readAllLines(write(table, "t.csv")).stream().skip(1))
            .containsExactly("\"'=HYPERLINK(\"\"http://x\"\")\"", "'+cmd|' /C calc'!A0", "'@SUM(A1)", "+40 740-123.456", "-", "a=b");
    }

    @Test
    void writesAWorkbookOfExcel() throws Exception {
        final var table = table(List.of("id", "total", "text", "paid", "lines"), """
            [{"id": 1234567890123, "total": 120.50, "text": "=1+1 <b> & _x0041_ \\u0001", "paid": true, "lines": [{"sku": "a"}]},
             {"id": 12345678901234567890, "total": 1e400, "text": "", "paid": null}]""");

        final var file = write(table, "orders.xlsx");

        final var cells = readCells(file);
        assertThat(cells).containsExactly(Map.entry("A1", "id"), Map.entry("B1", "total"), Map.entry("C1", "text"), Map.entry("D1", "paid"),
            Map.entry("E1", "lines"), Map.entry("A2", "n 1234567890123"), Map.entry("B2", "n 120.50"), Map.entry("C2", "=1+1 <b> & _x005F_x0041_ \uFFFD"),
            Map.entry("D2", "b 1"), Map.entry("E2", "[{\"sku\":\"a\"}]"), Map.entry("A3", "12345678901234567890"), Map.entry("B3", "1E+400"));
    }

    @Test
    void namesTheColumnsAfterTheLastLetter() throws Exception {
        final var titles = IntStream.range(0, 703).mapToObj(index -> "c" + index).toList();

        assertThat(readCells(write(table(titles, "[{}]"), "wide.xlsx")))
            .containsEntry("Z1", "c25").containsEntry("AA1", "c26").containsEntry("ZZ1", "c701").containsEntry("AAA1", "c702");
    }

    @Test
    void cutsWhatIsTooLongForExcel() throws Exception {
        final var table = table(List.of("text"), "[{\"text\": \"" + "x".repeat(40_000) + "\"}]");
        final var file = directory.resolve("long.xlsx");

        assertThat(TableFile.write(table, file)).isEqualTo(1);
        assertThat(readCells(file).get("A2")).hasSize(32_767).endsWith("x…");
        assertThat(TableFile.write(table, directory.resolve("long.csv"))).isZero();
        assertThat(Files.size(directory.resolve("long.csv"))).isGreaterThan(40_000);
    }

    @Test
    void keepsThePreviousFileWhenItFails() throws IOException {
        final var file = Files.writeString(directory.resolve("orders.xlsx"), "before");
        final var row = JsonLocation.root(Json.parse("{}").orElseThrow());
        final var table = new ExportTable(List.of("id"), Collections.nCopies(1_048_576, row), _ -> List.of());

        assertThatThrownBy(() -> TableFile.write(table, file)).isInstanceOf(ApiException.class).hasMessageContaining("1048575 rows");

        assertThat(file).hasContent("before");
        assertThat(directory).isDirectoryNotContaining(other -> !other.equals(file));
    }

    private Path write(ExportTable table, String name) {
        final var file = directory.resolve(name);
        assertThat(TableFile.write(table, file)).isZero();
        return file;
    }

    private static ExportTable table(List<String> titles, String json) {
        final var rows = JsonLocation.root(Json.parse(json).orElseThrow()).children();
        return new ExportTable(titles, rows, row -> titles.stream().map(title -> row.getNode().get(title)).toList());
    }

    /**
     * The cells by their places. A number and a boolean have their type in front of them.
     */
    private static Map<String, String> readCells(Path file) throws Exception {
        final var result = new LinkedHashMap<String, String>();
        try (var archive = new ZipFile(file.toFile())) {
            final var builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
            for (final var entry : Collections.list(archive.entries())) {
                // All of them must be good XML
                final var document = builder.parse(archive.getInputStream(entry));
                final var cells = document.getElementsByTagName("c");
                for (int i = 0; i < cells.getLength(); i++) {
                    final var cell = (Element) cells.item(i);
                    final var type = cell.getAttribute("t");
                    result.put(cell.getAttribute("r"), ("inlineStr".equals(type) ? "" : type.isEmpty() ? "n " : type + " ") + cell.getTextContent());
                }
            }
        }
        return result;
    }

}
