package org.eugene.controller;

import org.apache.hadoop.fs.Path;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One open file. The table requests a page and exports traverse the full source. */
public final class ViewerRows {
    private final Path path;
    private final ParquetPages pages;
    private final List<List<String>> memory;

    private ViewerRows(Path path, ParquetPages pages, List<List<String>> memory) {
        this.path = path;
        this.pages = pages;
        this.memory = memory;
    }

    public static ViewerRows paged(ParquetPages pages) {
        return new ViewerRows(pages.layout().source().path(), pages, null);
    }

    public static ViewerRows loaded(Path path, List<List<String>> rows) {
        return new ViewerRows(path, null, rows);
    }

    public long size() {
        return pages == null ? memory.size() : pages.layout().rows();
    }

    public java.nio.file.Path localFile() {
        var uri = path.toUri();
        if (uri.getAuthority() != null) return null;
        if (uri.getScheme() == null) return java.nio.file.Path.of(uri.getPath());
        return "file".equalsIgnoreCase(uri.getScheme()) ? java.nio.file.Path.of(uri) : null;
    }

    public List<List<String>> read(long offset, int limit) throws IOException {
        if (pages != null) {
            // Only the grid needs to distinguish missing values from literal "NULL".
            var rows = new ArrayList<List<String>>();
            pages.scan(offset, limit, record -> rows.add(ParquetDisplay.row(record, null)));
            return rows;
        }
        int from = Math.toIntExact(offset);
        return memory.subList(from, from + Math.min(limit, memory.size() - from));
    }

    public boolean supportsTypedExport() {
        return pages != null;
    }

    @FunctionalInterface
    public interface Sink<T> {
        void write(T row) throws IOException;
    }

    public void scanDisplay(long offset, long count, Sink<List<String>> sink) throws IOException {
        if (count == 0) return;
        if (pages != null) {
            pages.scan(offset, count, record -> sink.write(ParquetDisplay.row(record)));
        } else {
            for (var row : read(offset, Math.toIntExact(count))) sink.write(row);
        }
    }

    public void scanTyped(long offset, long count, List<String> columns, Sink<Map<String, Object>> sink)
            throws IOException {
        if (pages == null) throw new IOException("Typed export requires a local Parquet file in viewer mode.");
        if (count == 0) return;
        int[] indexes = columns.stream().mapToInt(pages.schema()::getFieldIndex).toArray();
        pages.scan(offset, count, record -> {
            var values = new LinkedHashMap<String, Object>();
            for (int i = 0; i < indexes.length; i++) {
                values.put(columns.get(i), ParquetValues.EXPORT.field(record, indexes[i]));
            }
            sink.write(values);
        });
    }
}
