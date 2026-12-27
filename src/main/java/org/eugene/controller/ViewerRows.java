package org.eugene.controller;

import org.apache.hadoop.fs.Path;

import java.io.IOException;
import java.util.List;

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
        if (pages != null) return pages.read(offset, limit);
        int from = Math.toIntExact(offset);
        return memory.subList(from, from + Math.min(limit, memory.size() - from));
    }

    @FunctionalInterface
    public interface Sink {
        void write(List<String> row) throws IOException;
    }

    public void forEachRow(Sink sink) throws IOException {
        if (pages != null) {
            pages.forEachRow(record -> sink.write(ParquetDisplay.row(record)));
        } else {
            for (var row : memory) sink.write(row);
        }
    }
}
