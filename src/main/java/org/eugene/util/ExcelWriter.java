package org.eugene.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.eugene.controller.ViewerRows;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Keep only the active sheet's row window in memory. */
final class ExcelWriter {
    private static final SpreadsheetVersion EXCEL = SpreadsheetVersion.EXCEL2007;
    static final int ROWS_PER_SHEET = EXCEL.getMaxRows() - 1;
    private static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    @FunctionalInterface
    interface Progress {
        void written() throws IOException;
    }

    private final SXSSFWorkbook workbook;
    private final CellStyle heading;
    private final List<String> columns;
    private SXSSFSheet sheet;
    private int rows;
    private long sourceRow;

    static void validateColumns(List<String> columns) throws IOException {
        if (columns.size() > EXCEL.getMaxColumns()) {
            throw new IOException("Excel supports at most 16,384 columns. Select fewer columns or use CSV or JSONL.");
        }
        for (int i = 0; i < columns.size(); i++) validateText(columns.get(i), "Header " + (i + 1));
    }

    static void write(OutputStream stream, ViewerRows source, RowExporter.Options options, Progress progress)
            throws IOException {
        // POI 5.5.1 closes and disposes the compressed sheet files in close().
        try (var book = new SXSSFWorkbook(100)) {
            book.setCompressTempFiles(true);
            book.setShouldCalculateSheetDimensions(false);
            var writer = new ExcelWriter(book, options);
            source.scanTyped(options.offset(), options.count(), options.columns(), values -> {
                writer.append(values);
                progress.written();
            });
            writer.finishSheet();
            RowExporter.checkCancelled();
            // Packing the workbook can take a while after the last record has been read.
            var output = new BufferedOutputStream(stream) {
                @Override public void write(byte[] data, int offset, int length) throws IOException {
                    RowExporter.checkCancelled();
                    super.write(data, offset, length);
                }
            };
            book.write(output);
            output.flush();
        }
    }

    private ExcelWriter(SXSSFWorkbook book, RowExporter.Options options) {
        workbook = book;
        columns = options.columns();
        sourceRow = options.offset();
        heading = book.createCellStyle();
        var font = book.createFont();
        font.setBold(true);
        heading.setFont(font);
        startSheet();
    }

    private void startSheet() {
        sheet = workbook.createSheet("Data " + (workbook.getNumberOfSheets() + 1));
        sheet.createFreezePane(0, 1);
        sheet.setDefaultColumnWidth(20);
        var header = sheet.createRow(0);
        for (int i = 0; i < columns.size(); i++) {
            var cell = header.createCell(i);
            cell.setCellValue(columns.get(i));
            cell.setCellStyle(heading);
        }
        rows = 0;
    }

    private void finishSheet() throws IOException {
        var range = new CellRangeAddress(0, rows, 0, columns.size() - 1);
        sheet.setAutoFilter(range);
        // Once flushed, SXSSF no longer sees the last row when calculating the used range.
        workbook.getXSSFWorkbook().getSheetAt(workbook.getNumberOfSheets() - 1).setDimensionOverride(range);
        sheet.flushRows();
    }

    private void append(Map<String, Object> values) throws IOException {
        if (rows == ROWS_PER_SHEET) {
            finishSheet();
            startSheet();
        }
        sourceRow++;
        var row = sheet.createRow(++rows);
        for (int i = 0; i < columns.size(); i++) {
            String name = columns.get(i);
            Object value = values.get(name);
            if (value == null) continue;
            Cell cell = row.createCell(i);
            if (value instanceof Boolean flag) {
                cell.setCellValue(flag);
            } else if (value instanceof Number number && fitsExcel(number)) {
                cell.setCellValue(number.doubleValue());
            } else {
                String text = value instanceof Map || value instanceof List ? JSON.toJson(value) : value.toString();
                validateText(text, "Row " + sourceRow + ", column " + name);
                cell.setCellValue(text);
            }
        }
    }

    private static boolean fitsExcel(Number number) {
        if (number instanceof Integer) return true;
        if (number instanceof Long n) return n > -1_000_000_000_000_000L && n < 1_000_000_000_000_000L;
        var decimal = new BigDecimal(number.toString());
        double value = number.doubleValue();
        return decimal.signum() == 0 || decimal.precision() <= 15 && Double.isFinite(value)
                && Math.abs(value) >= Double.MIN_NORMAL;
    }

    private static void validateText(String text, String location) throws IOException {
        if (text.length() > EXCEL.getMaxTextLength()) {
            throw new IOException(location + " exceeds Excel's 32,767-character cell limit. Use CSV or JSONL.");
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c < 32 && c != '\n' && c != '\r' && c != '\t') || c == 0xfffe || c == 0xffff) {
                throw new IOException(location + " contains a character unsupported by Excel. Use CSV or JSONL.");
            }
        }
    }
}
