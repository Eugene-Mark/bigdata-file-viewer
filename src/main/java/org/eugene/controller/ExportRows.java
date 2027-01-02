package org.eugene.controller;

import org.eugene.core.parquet.ParquetCompression;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** A bounded-memory source for a single export. Offsets are relative to this result. */
public interface ExportRows {
    @FunctionalInterface
    interface Sink<T> {
        void write(T row) throws IOException;
    }

    long size();
    Path localFile();
    default ParquetDataset dataset() { return null; }
    default boolean isInput(Path target) throws IOException {
        if (!java.nio.file.Files.exists(target)) return false;
        if (dataset() != null) {
            for (var part : dataset().parts()) {
                if (java.nio.file.Files.isSameFile(target, part.file())) return true;
            }
            return false;
        }
        return localFile() != null && java.nio.file.Files.isSameFile(localFile(), target);
    }
    void scanDisplay(long offset, long count, Sink<List<String>> sink) throws IOException;
    void scanTyped(long offset, long count, List<String> columns, Sink<Map<String, Object>> sink) throws IOException;
    default void writeParquet(Path output, long offset, long count, List<String> columns,
                              ParquetCompression compression) throws IOException {
        throw new IOException("Parquet export requires a local Parquet file.");
    }
    default void cancel() {}
}
