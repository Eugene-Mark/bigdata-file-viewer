package org.eugene.controller;

import org.eugene.core.parquet.ParquetCompression;
import org.apache.hadoop.fs.Path;
import org.eugene.core.parquet.filter.ParquetExport;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One open file or dataset. The table requests a page and exports traverse the full source. */
public final class ViewerRows implements ExportRows {
    private final Path path;
    private final ParquetDataset dataset;
    private volatile ParquetExport activeExport;
    private final ParquetPages pages;
    private final List<List<String>> memory;

    public ViewerRows(ParquetDataset dataset) {
        this.dataset = dataset;
        path = new Path(dataset.root().toUri());
        pages = null;
        memory = null;
    }

    @Override public ParquetDataset dataset() { return dataset; }

    private ViewerRows(Path path, ParquetPages pages, List<List<String>> memory) {
        dataset = null;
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
        if (dataset != null) return dataset.size();
        return pages == null ? memory.size() : pages.layout().rows();
    }

    public java.nio.file.Path localFile() {
        if (dataset != null) return dataset.root();
        var uri = path.toUri();
        if (uri.getAuthority() != null) return null;
        if (uri.getScheme() == null) return java.nio.file.Path.of(uri.getPath());
        return "file".equalsIgnoreCase(uri.getScheme()) ? java.nio.file.Path.of(uri) : null;
    }

    public List<List<String>> read(long offset, int limit) throws IOException {
        if (supportsTypedExport()) {
            var rows = new ArrayList<List<String>>();
            scanDisplay(offset, limit, rows::add);
            return rows;
        }
        int from = Math.toIntExact(offset);
        return memory.subList(from, from + Math.min(limit, memory.size() - from));
    }

    public org.apache.parquet.schema.MessageType parquetSchema() {
        return dataset == null ? pages.schema() : dataset.schema();
    }

    public boolean supportsTypedExport() {
        return pages != null || dataset != null;
    }

    public void verifyUnchanged() throws IOException {
        if (dataset != null) {
            dataset.verify();
            return;
        }
        var source = pages.layout().source();
        var attrs = java.nio.file.Files.readAttributes(localFile(), java.nio.file.attribute.BasicFileAttributes.class);
        if (attrs.size() != source.length() || attrs.lastModifiedTime().toMillis() != source.modified()) {
            throw new IOException("Source file changed. Reopen it before exporting.");
        }
    }

    @Override public void writeParquet(java.nio.file.Path output, long offset, long count, List<String> columns,
                                       ParquetCompression compression) throws IOException {
        if (!supportsTypedExport()) throw new IOException("Parquet export requires a local Parquet file.");
        var export = new ParquetExport();
        activeExport = export;
        try {
            export.write(this, output, columns, "", offset, count, size(), compression);
        } finally {
            activeExport = null;
        }
    }

    @Override public void cancel() {
        var export = activeExport;
        if (export != null) export.cancel();
    }

    public void scanDisplay(long offset, long count, Sink<List<String>> sink) throws IOException {
        if (count == 0) return;
        if (dataset != null) {
            dataset.scan(offset, count, (record, extras) -> {
                var row = ParquetDisplay.row(record, null);
                row.addAll(extras);
                sink.write(row);
            });
        } else if (pages != null) {
            pages.scan(offset, count, record -> sink.write(ParquetDisplay.row(record, null)));
        } else {
            for (var row : read(offset, Math.toIntExact(count))) sink.write(row);
        }
    }

    public void scanTyped(long offset, long count, List<String> columns, Sink<Map<String, Object>> sink)
            throws IOException {
        if (!supportsTypedExport()) throw new IOException("Typed export requires a local Parquet file.");
        if (count == 0) return;
        int[] indexes = columns.stream().mapToInt(parquetSchema()::getFieldIndex).toArray();
        ParquetDataset.Consumer consumer = (record, extras) -> {
            int physical = record.getType().getFieldCount();
            var values = new LinkedHashMap<String, Object>();
            for (int i = 0; i < indexes.length; i++) {
                values.put(columns.get(i), indexes[i] < physical
                        ? ParquetValues.EXPORT.field(record, indexes[i]) : extras.get(indexes[i] - physical));
            }
            sink.write(values);
        };
        if (dataset != null) dataset.scan(offset, count, consumer);
        else pages.scan(offset, count, record -> consumer.accept(record, List.of()));
    }
}
