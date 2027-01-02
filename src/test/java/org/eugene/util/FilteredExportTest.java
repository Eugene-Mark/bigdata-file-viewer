package org.eugene.util;

import com.google.gson.JsonParser;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.duckdb.DuckDBDriver;
import org.eugene.controller.ExportRows;
import org.eugene.core.parquet.ParquetCompression;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.eugene.core.parquet.filter.DuckDbFilterEngine;
import org.eugene.core.parquet.filter.FilterSession;
import org.eugene.core.parquet.filter.FilteredRows;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.eugene.util.RowExporter.Format.*;
import static org.junit.Assert.*;

public class FilteredExportTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Path input;
    private ViewerRows file;
    private List<String> schema;
    private static final List<String> SELECTED = List.of("flag", "id", "amount", "note", "items");

    @Before public void setup() throws Exception {
        input = folder.getRoot().toPath().resolve("data.parquet");
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("""
                    COPY (SELECT i AS id, i%%2=0 AS flag,
                    123456789012345678.123456789012345678::DECIMAL(38,18) AS amount,
                    CASE WHEN i=0 THEN NULL WHEN i=2 THEN 'NULL' WHEN i=4 THEN ''
                    ELSE '東京,"hi"' || chr(10) || 'line' END AS note,
                    [i,NULL] AS items FROM range(5000) t(i)) TO '%s' (FORMAT PARQUET)
                    """.formatted(input.toString().replace("'", "''")));
        }
        var pages = new ParquetPages(new org.apache.hadoop.fs.Path(input.toUri()));
        file = ViewerRows.paged(pages);
        schema = pages.schema().getFields().stream().map(f -> f.getName()).toList();
    }

    private FilteredRows matches(String predicate, long page) throws Exception {
        try (var engine = new DuckDbFilterEngine(input)) {
            var result = engine.index(predicate);
            var snapshot = new FilterSession.Snapshot(FilterSession.State.READY, predicate, result.page(page),
                    page, result.count(), result.pageCount(), null);
            return new FilteredRows(file, snapshot, schema);
        }
    }

    private Path write(ExportRows source, RowExporter.Format format, long offset, long count,
                       List<String> columns) throws Exception {
        var path = input.resolveSibling("export" + format.extension);
        var options = new RowExporter.Options(format, offset, count, columns, ",", true, true);
        RowExporter.write(path, source, schema, options, n -> {});
        return path;
    }

    @Test public void streamsAllMatchesInFileOrderAndPreservesTypes() throws Exception {
        var rows = matches("flag AND id < 410", 3);
        var array = JsonParser.parseString(Files.readString(write(rows, JSON, 0, 205, SELECTED))).getAsJsonArray();
        var lines = Files.readAllLines(write(rows, JSONL, 0, 205, SELECTED));
        assertEquals(205, array.size());
        assertEquals(205, lines.size());
        for (int i = 0; i < 205; i++) {
            var row = array.get(i).getAsJsonObject();
            assertEquals(SELECTED, List.copyOf(row.keySet()));
            assertEquals(row, JsonParser.parseString(lines.get(i)));
            assertTrue(row.getAsJsonPrimitive("flag").isBoolean());
            assertTrue(row.getAsJsonPrimitive("id").isNumber());
            assertEquals(i * 2, row.get("id").getAsInt());
            assertEquals(new BigDecimal("123456789012345678.123456789012345678"), row.get("amount").getAsBigDecimal());
            assertTrue(row.getAsJsonArray("items").get(1).isJsonNull());
        }
        assertTrue(array.get(0).getAsJsonObject().get("note").isJsonNull());
        assertEquals("NULL", array.get(1).getAsJsonObject().get("note").getAsString());
        assertEquals("", array.get(2).getAsJsonObject().get("note").getAsString());
        assertEquals("東京,\"hi\"\nline", array.get(3).getAsJsonObject().get("note").getAsString());
    }

    @Test public void exportsLastPageAndEscapesCsv() throws Exception {
        var rows = matches("flag AND id < 410", 3);
        var csv = Files.readString(write(rows, CSV, 200, 5, List.of("id", "note")));
        var expected = new StringBuilder("id,note\r\n");
        for (int i = 400; i < 410; i += 2) expected.append(i).append(",\"東京,\"\"hi\"\"\nline\"\r\n");
        assertEquals(expected.toString(), csv);
        try (var book = new XSSFWorkbook(write(rows, XLSX, 200, 5, SELECTED).toFile())) {
            var sheet = book.getSheetAt(0);
            assertEquals(5, sheet.getLastRowNum());
            assertEquals("flag", sheet.getRow(0).getCell(0).getStringCellValue());
            assertTrue(sheet.getRow(1).getCell(0).getBooleanCellValue());
            assertEquals(408, sheet.getRow(5).getCell(1).getNumericCellValue(), 0);
            assertEquals("123456789012345678.123456789012345678", sheet.getRow(1).getCell(2).getStringCellValue());
            assertEquals("[400,null]", sheet.getRow(1).getCell(4).getStringCellValue());
        }
    }

    @Test public void distinguishesCsvNullMarkerAndTextAndChecksFullWorkbook() throws Exception {
        var rows = matches("flag AND id < 410", 3);
        var csv = Files.readString(write(rows, CSV, 0, 205, List.of("id", "note")));
        assertTrue(csv.startsWith("id,note\r\n0,NULL\r\n2,\"NULL\"\r\n4,\r\n"));
        try (var book = new XSSFWorkbook(write(rows, XLSX, 0, 205, SELECTED).toFile())) {
            var sheet = book.getSheetAt(0);
            assertEquals(205, sheet.getLastRowNum());
            assertNull(sheet.getRow(1).getCell(3));
            for (int i = 0; i < 205; i++) assertEquals(i * 2, sheet.getRow(i + 1).getCell(1).getNumericCellValue(), 0);
        }
    }

    @Test public void zeroMatchesPreserveEmptyFormat() throws Exception {
        var rows = matches("FALSE", 1);
        assertEquals("[]", Files.readString(write(rows, JSON, 0, 0, schema)));
        assertEquals(0, Files.size(write(rows, JSONL, 0, 0, schema)));
        assertEquals("id\r\n", Files.readString(write(rows, CSV, 0, 0, List.of("id"))));
    }

    @Test public void cancellationAndChangedInputLeaveOriginalIntact() throws Exception {
        var rows = matches("TRUE", 1);
        var path = input.resolveSibling("export.csv");
        Files.writeString(path, "original");
        var options = new RowExporter.Options(CSV, 0, rows.size(), schema, ",", true, false);
        assertThrows(IOException.class, () -> RowExporter.write(path, rows, schema, options, n -> rows.cancel()));
        assertEquals("original", Files.readString(path));
        assertEquals(2, folder.getRoot().list().length);
        var fresh = matches("TRUE", 1);
        Files.writeString(input, "replaced");
        assertThrows(IOException.class, () -> RowExporter.write(path, fresh, schema, options, n -> {}));
        assertEquals("original", Files.readString(path));
    }

    @Test public void parquetKeepsTypesAndOrderAcrossScopes() throws Exception {
        var rows = matches("flag AND id < 410", 3);
        var out = write(rows, PARQUET, 0, 205, SELECTED);
        try (var db = new DuckDbFilterEngine(out)) {
            var preview = db.preview("id < 6");
            assertEquals(SELECTED, preview.columns());
            assertEquals("123456789012345678.123456789012345678", preview.rows().get(0).get(2));
            assertNull(preview.rows().get(0).get(3));
            assertEquals("NULL", preview.rows().get(1).get(3));
            assertEquals("", preview.rows().get(2).get(3));
            assertEquals("[4,null]", preview.rows().get(2).get(4));
            assertEquals(205, db.index("flag").count());
        }
        try (var db = new DuckDbFilterEngine(write(rows, PARQUET, 200, 5, List.of("id")))) {
            assertEquals(List.of("400", "402", "404", "406", "408"),
                    db.preview("TRUE").rows().stream().map(row -> row.get(0)).toList());
        }
        try (var db = new DuckDbFilterEngine(write(file, PARQUET, 1000, 1, schema))) {
            assertEquals("1000", db.preview("TRUE").rows().get(0).get(0));
        }
        try (var db = new DuckDbFilterEngine(write(matches("FALSE", 1), PARQUET, 0, 0, schema))) {
            assertEquals(schema, db.preview("TRUE").columns());
            assertEquals(0, db.index("TRUE").count());
        }
    }

    @Test public void quotedNamesAndNestedTypesRoundTripThroughSqlAndParquet() throws Exception {
        var special = input.resolveSibling("buyer's data.parquet");
        var names = List.of("select", "a\"b", "raw data", "details", "stamp");
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("""
                    COPY (SELECT 'abc' AS "select", 12.34::DECIMAL(8,2) AS "a""b",
                      from_hex('00ff01') AS "raw data", {'first name': 'Ada', 'ids': [1,2]} AS details,
                      TIMESTAMP '2026-01-01 01:02:03.456789' AS stamp)
                    TO '%s' (FORMAT PARQUET)
                    """.formatted(special.toString().replace("'", "''")));
            var source = ViewerRows.paged(new ParquetPages(new org.apache.hadoop.fs.Path(special.toUri())));
            var target = input.resolveSibling("out'put.parquet");
            RowExporter.write(target, source, names, new RowExporter.Options(PARQUET, 0, 1, names, "", false, false),
                    n -> assertEquals(1, n));
            try (var engine = new DuckDbFilterEngine(target)) {
                String ddl = engine.createTableSql("my \"table\"");
                assertTrue(ddl.contains("\"a\"\"b\" DECIMAL(8,2)"));
                assertTrue(ddl.contains("\"raw data\" BLOB"));
                stmt.execute(ddl);
                stmt.execute("INSERT INTO \"my \"\"table\"\"\" SELECT * FROM read_parquet('"
                        + target.toString().replace("'", "''") + "')");
                try (var rs = stmt.executeQuery("""
                        SELECT hex("raw data"), details."first name", details.ids[2], microsecond(stamp)
                        FROM "my ""table""\"
                        """)) {
                    assertTrue(rs.next());
                    assertEquals("00FF01", rs.getString(1));
                    assertEquals("Ada", rs.getString(2));
                    assertEquals(2, rs.getInt(3));
                    assertEquals(3456789, rs.getLong(4));
                }
            }
        }
    }

    @Test public void writesSelectedCompressionToEveryColumnChunk() throws Exception {
        var target = input.resolveSibling("codec.parquet");
        var rows = matches("id < 5", 1);
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            for (var codec : ParquetCompression.values()) {
                var options = new RowExporter.Options(PARQUET, 0, 5, schema, "", false, false, codec);
                RowExporter.write(target, rows, schema, options, n -> {});
                try (var rs = stmt.executeQuery("SELECT DISTINCT compression FROM parquet_metadata('"
                        + target.toString().replace("'", "''") + "')")) {
                    assertTrue(rs.next());
                    assertEquals(codec.name(), rs.getString(1));
                    assertFalse(rs.next());
                }
                var pages = new ParquetPages(new org.apache.hadoop.fs.Path(target.toUri()));
                assertEquals(file.read(0, 5), ViewerRows.paged(pages).read(0, 5));
            }
        }
    }

    @Test public void parquetFailureAndCancellationDoNotReplaceFiles() throws Exception {
        var options = new RowExporter.Options(PARQUET, 0, file.size(), schema, "", false, false);
        assertThrows(IOException.class, () -> RowExporter.write(input, file, schema, options, n -> {}));
        var target = input.resolveSibling("export.parquet");
        Files.writeString(target, "original");
        var rows = matches("TRUE", 1);
        rows.cancel();
        assertThrows(IOException.class, () -> RowExporter.write(target, rows, schema, options, n -> {}));
        Files.writeString(input, "changed");
        assertThrows(IOException.class, () -> RowExporter.write(target, file, schema, options, n -> {}));
        assertEquals("original", Files.readString(target));
        assertEquals(2, folder.getRoot().list().length);
    }
}
