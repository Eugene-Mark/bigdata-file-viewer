package org.eugene.util;

import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.schema.MessageTypeParser;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.function.LongConsumer;

import static org.junit.Assert.*;

public class ExcelWriterTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private static final List<String> COLUMNS = List.of("id", "total", "name", "details", "paid", "quantity");
    private static final String FORMULA = "=SUM(A1:A2)";

    private ViewerRows sample(int count, String name) throws IOException {
        var path = new org.apache.hadoop.fs.Path(folder.getRoot().toURI().resolve("input.parquet"));
        var schema = MessageTypeParser.parseMessageType("""
                message orders {
                  required int64 id;
                  required int64 total (DECIMAL(18,2));
                  optional binary name (UTF8);
                  optional group details { required binary city (UTF8); }
                  required boolean paid;
                  required int32 quantity;
                }
                """);
        var factory = new SimpleGroupFactory(schema);
        try (var writer = ExampleParquetWriter.builder(path).withType(schema).build()) {
            for (int i = 0; i < count; i++) {
                var row = factory.newGroup().append("id", 9007199254740993L + i)
                        .append("total", i == 0 ? 123456789012345678L : 123L)
                        .append("paid", true).append("quantity", i);
                if (name != null) row.append("name", name);
                row.addGroup("details").append("city", "上海");
                writer.write(row);
            }
        }
        return ViewerRows.paged(new ParquetPages(path));
    }

    private Path output() {
        return folder.getRoot().toPath().resolve("orders.xlsx");
    }

    private void export(ViewerRows source, LongConsumer progress) throws IOException {
        var options = new RowExporter.Options(RowExporter.Format.XLSX, 0, source.size(), COLUMNS, ",", false, false);
        RowExporter.write(output(), source, COLUMNS, options, progress);
    }

    @Test
    public void preservesPrecisionAndLiteralTextAfterWindowIsFlushed() throws IOException {
        export(sample(102, FORMULA), n -> {});
        try (var input = Files.newInputStream(output()); var book = new XSSFWorkbook(input)) {
            var sheet = book.getSheetAt(0);
            assertEquals("A1:F103", sheet.getDimension().formatAsString());
            assertTrue(sheet.getPaneInformation().isFreezePane());
            assertEquals("A1:F103", sheet.getCTWorksheet().getAutoFilter().getRef());
            assertEquals("id", sheet.getRow(0).getCell(0).getStringCellValue());
            var first = sheet.getRow(1);
            assertEquals("9007199254740993", first.getCell(0).getStringCellValue());
            assertEquals("1234567890123456.78", first.getCell(1).getStringCellValue());
            assertEquals(CellType.STRING, first.getCell(2).getCellType());
            assertEquals(FORMULA, first.getCell(2).getStringCellValue());
            assertEquals("{\"city\":\"上海\"}", first.getCell(3).getStringCellValue());
            assertTrue(first.getCell(4).getBooleanCellValue());
            assertEquals(1.23, sheet.getRow(2).getCell(1).getNumericCellValue(), 0.0);
            assertEquals(101, sheet.getRow(102).getCell(5).getNumericCellValue(), 0.0);
        }
    }

    @Test
    public void emptyExportKeepsHeader() throws IOException {
        export(sample(0, null), n -> {});
        try (var input = Files.newInputStream(output()); var book = new XSSFWorkbook(input)) {
            assertEquals(1, book.getNumberOfSheets());
            assertEquals(1, book.getSheetAt(0).getPhysicalNumberOfRows());
            assertEquals("quantity", book.getSheetAt(0).getRow(0).getCell(5).getStringCellValue());
        }
    }

    @Test
    public void currentPageAndVisibleColumns() throws IOException {
        var source = sample(10, null);
        var options = new RowExporter.Options(RowExporter.Format.XLSX, 8, 2, List.of("quantity", "name"), ",", true, false);
        RowExporter.write(output(), source, COLUMNS, options, n -> {});
        try (var input = Files.newInputStream(output()); var book = new XSSFWorkbook(input)) {
            var sheet = book.getSheetAt(0);
            assertEquals(3, sheet.getPhysicalNumberOfRows());
            assertEquals("quantity", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals(8, sheet.getRow(1).getCell(0).getNumericCellValue(), 0.0);
            assertNull(sheet.getRow(1).getCell(1));
        }
    }

    @Test
    public void respectsExcelLimits() throws IOException {
        assertEquals(1, RowExporter.excelSheets(0));
        assertEquals(1, RowExporter.excelSheets(1048575));
        assertEquals(2, RowExporter.excelSheets(1048576));
        assertEquals(47, RowExporter.excelSheets(48599071));
        ExcelWriter.validateColumns(Collections.nCopies(16384, "col"));
        assertThrows(IOException.class, () -> ExcelWriter.validateColumns(Collections.nCopies(16385, "col")));
        ExcelWriter.validateColumns(List.of("x".repeat(32767)));
        Files.writeString(output(), "original");
        var source = sample(1, "x".repeat(32768));
        var failure = assertThrows(IOException.class, () -> export(source, n -> {}));
        assertTrue(failure.getMessage().contains("Row 1, column name"));
        assertEquals("original", Files.readString(output()));
    }

    @Test
    public void cancellingAfterFlushKeepsExistingDestination() throws IOException {
        var source = sample(1100, "value");
        Files.writeString(output(), "original");
        try {
            assertThrows(IOException.class, () -> export(source, n -> Thread.currentThread().interrupt()));
        } finally {
            Thread.interrupted();
        }
        assertEquals("original", Files.readString(output()));
        try (var files = Files.list(folder.getRoot().toPath())) {
            assertFalse(files.anyMatch(f -> f.getFileName().toString().startsWith(".bdf-export-")));
        }
    }
}
