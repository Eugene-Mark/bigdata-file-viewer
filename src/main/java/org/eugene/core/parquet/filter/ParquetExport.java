package org.eugene.core.parquet.filter;

import org.eugene.core.parquet.ParquetCompression;
import org.eugene.controller.ViewerRows;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CancellationException;

/** One native COPY per export. Never round-trip through formatted grid strings. */
public final class ParquetExport {
    private final FilterTask task;
    private final ColumnSort sort;
    private final List<Long> pageIds;

    public ParquetExport() { this(new FilterTask(), null, List.of()); }
    ParquetExport(FilterTask task, ColumnSort sort, List<Long> pageIds) {
        this.pageIds = pageIds;
        this.task = task;
        this.sort = sort;
    }

    public void cancel() { task.cancel(); }

    public void write(ViewerRows file, Path output, List<String> columns, String predicate,
                      long offset, long count, long total, ParquetCompression compression) throws IOException {
        file.verifyUnchanged();
        try (var engine = new DuckDbFilterEngine(file.localFile(), output, sort, file.dataset())) {
            task.check();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Export cancelled");
            var schema = file.parquetSchema().getFields().stream().map(field -> field.getName()).toList();
            engine.columnTypes(schema);
            if (!schema.containsAll(columns) || columns.stream().distinct().count() != columns.size()) {
                throw new IOException("Select valid, unique columns.");
            }
            long written = engine.copyParquet(output, columns, predicate, offset, count,
                    count == total, pageIds, compression, task);
            task.check();
            if (written != count) throw new IOException("Row count changed. Reopen the file.");
            file.verifyUnchanged();
        } catch (CancellationException ex) {
            throw new InterruptedIOException("Export cancelled");
        } catch (SQLException ex) {
            throw new IOException("Parquet export failed: " + ex.getMessage(), ex);
        }
    }
}
