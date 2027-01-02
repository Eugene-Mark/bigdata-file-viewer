package org.eugene.core.parquet.filter;

import org.eugene.controller.ParquetDataset;
import org.eugene.core.parquet.ParquetCompression;
import com.google.gson.JsonParser;
import org.eugene.controller.ExportRows;
import org.eugene.controller.ViewerRows;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/** Snapshot of the applied predicate and displayed page. No session connection crosses threads. */
public final class FilteredRows implements ExportRows {
    private final ViewerRows file;
    private final FilterSession.Snapshot snapshot;
    private final List<String> schema;
    private final FilterTask task = new FilterTask();

    public FilteredRows(ViewerRows file, FilterSession.Snapshot snapshot, List<String> schema) {
        if (snapshot.state() != FilterSession.State.READY || !file.supportsTypedExport()) {
            throw new IllegalStateException("Wait for the filter to finish before exporting.");
        }
        this.file = file;
        this.snapshot = snapshot;
        this.schema = List.copyOf(schema);
    }

    @Override public long size() { return snapshot.count(); }
    @Override public ParquetDataset dataset() { return file.dataset(); }
    @Override public Path localFile() { return file.localFile(); }
    @Override public void cancel() { task.cancel(); }

    @Override public void writeParquet(Path output, long offset, long count, List<String> columns,
                                       ParquetCompression compression) throws IOException {
        if (!snapshot.page().columns().equals(schema)) throw new IOException("Filter schema differs from file.");
        long start = (snapshot.number() - 1) * DuckDbFilterEngine.PREVIEW_ROWS;
        boolean current = offset == start && count == snapshot.page().rows().size();
        if (!current && (offset != 0 || count != size())) {
            throw new IOException("Select all matches or the displayed page.");
        }
        var export = new ParquetExport(task, snapshot.sort(), snapshot.page().sourceRows());
        export.write(file, output, columns, snapshot.expression(), offset, count, size(), compression);
    }

    @Override public void scanDisplay(long offset, long count, Sink<List<String>> sink) throws IOException {
        scan(offset, count, (row, types) -> sink.write(row));
    }

    @Override public void scanTyped(long offset, long count, List<String> columns, Sink<Map<String, Object>> sink)
            throws IOException {
        int[] indexes = columns.stream().mapToInt(schema::indexOf).toArray();
        scan(offset, count, (row, types) -> {
            var record = new LinkedHashMap<String, Object>();
            for (int index : indexes) {
                record.put(schema.get(index), typed(row.get(index), types.get(index)));
            }
            sink.write(record);
        });
    }

    @FunctionalInterface
    private interface Consumer {
        void accept(List<String> row, List<String> types) throws IOException;
    }

    private void scan(long offset, long count, Consumer consumer) throws IOException {
        file.verifyUnchanged();
        if (!snapshot.page().columns().equals(schema)) throw new IOException("Filter schema differs from file.");
        try (var engine = new DuckDbFilterEngine(localFile(), null, snapshot.sort(), dataset())) {
            task.check();
            var types = engine.columnTypes(schema);
            var displayed = snapshot.page().rows();
            long start = (snapshot.number() - 1) * DuckDbFilterEngine.PREVIEW_ROWS;
            if (offset == start && count == displayed.size()) {
                for (var row : displayed) {
                    task.check();
                    consumer.accept(row, types);
                }
            } else if (offset == 0 && count == size()) {
                engine.stream(snapshot.expression(), task, row -> consumer.accept(row, types));
            } else {
                throw new IOException("Select all matches or the displayed page.");
            }
            task.check();
            file.verifyUnchanged();
        } catch (CancellationException ex) {
            throw new InterruptedIOException("Export cancelled");
        } catch (SQLException ex) {
            throw new IOException("Filtered export failed: " + ex.getMessage(), ex);
        }
    }

    // Use the same display projection for UTC timestamps, binary and nested columns.
    private static Object typed(String value, String type) {
        if (value == null) return null;
        if (type.startsWith("STRUCT(") || type.startsWith("MAP(") || type.endsWith("]")) {
            return JsonParser.parseString(value);
        }
        if (type.startsWith("DECIMAL(")) return new BigDecimal(value);
        return switch (type) {
            case "BOOLEAN" -> Boolean.valueOf(value);
            case "TINYINT", "SMALLINT", "INTEGER", "BIGINT", "HUGEINT",
                 "UTINYINT", "USMALLINT", "UINTEGER", "UBIGINT", "UHUGEINT" -> new BigDecimal(value);
            case "FLOAT", "DOUBLE" -> switch (value) {
                case "inf", "-inf", "nan" -> value;
                default -> new BigDecimal(value);
            };
            default -> value;
        };
    }
}
