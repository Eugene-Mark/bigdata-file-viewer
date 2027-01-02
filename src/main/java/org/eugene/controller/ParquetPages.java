package org.eugene.controller;

import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.Path;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.convert.GroupRecordConverter;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.util.HadoopInputFile;
import org.apache.parquet.io.ColumnIOFactory;
import org.apache.parquet.schema.MessageType;
import org.eugene.core.parquet.FooterSource;
import org.eugene.core.parquet.ParquetReader;
import org.eugene.model.ParquetLayout;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Immutable row-group index. Each request owns its stream and at most one row group. */
public final class ParquetPages {
    private final MessageType schema;
    private final ParquetLayout layout;
    // Exclusive row offsets. Empty groups share their predecessor's end.
    private final long[] ends;

    /** Exporters receive the original typed record and may abort on a write error. */
    @FunctionalInterface
    public interface RowConsumer {
        void accept(Group record) throws IOException;
    }

    public ParquetPages(Path path) throws IOException {
        this(path, new ParquetReader().getConfiguration());
    }

    ParquetPages(Path path, Configuration conf) throws IOException {
        var status = path.getFileSystem(conf).getFileStatus(path);
        try (var file = ParquetFileReader.open(HadoopInputFile.fromStatus(status, conf))) {
            var footer = file.getFooter();
            schema = footer.getFileMetaData().getSchema();
            layout = ParquetLayout.from(footer, FooterSource.of(status, conf));
            var blocks = footer.getBlocks();
            ends = new long[blocks.size()];
            long end = 0;
            for (int i = 0; i < ends.length; i++) {
                end = Math.addExact(end, blocks.get(i).getRowCount());
                ends[i] = end;
            }
        }
    }

    public MessageType schema() { return schema; }
    public ParquetLayout layout() { return layout; }

    static int groupAt(long[] ends, long offset) {
        int lo = 0, hi = ends.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ends[mid] <= offset) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** Return at most limit display rows starting at a zero-based offset. */
    public List<List<String>> read(long offset, int limit) throws IOException {
        var rows = new ArrayList<List<String>>();
        scan(offset, limit, record -> rows.add(ParquetDisplay.row(record)));
        return rows;
    }

    public void forEachRow(RowConsumer consumer) throws IOException {
        scan(0, Long.MAX_VALUE, consumer);
    }

    private HadoopInputFile checkedInput() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        var source = layout.source();
        var conf = source.configuration();
        var status = source.path().getFileSystem(conf).getFileStatus(source.path());
        if (status.getLen() != source.length() || status.getModificationTime() != source.modified()) {
            throw new IOException("File changed. Reopen it to continue.");
        }

        return HadoopInputFile.fromStatus(status, conf);
    }

    /** Stream a row range without formatting cells or retaining previously emitted records. */
    public void scan(long offset, long limit, RowConsumer consumer) throws IOException {
        Objects.requireNonNull(consumer);
        if (offset < 0 || offset > layout.rows() || limit < 1) {
            throw new IllegalArgumentException("Invalid page range");
        }
        long remaining = Math.min(layout.rows() - offset, limit);
        var input = checkedInput();
        if (remaining == 0) return;
        var columns = new ColumnIOFactory().getColumnIO(schema);
        try (var file = ParquetFileReader.open(input)) {
            for (int i = groupAt(ends, offset); remaining > 0; i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                long start = i == 0 ? 0 : ends[i - 1];
                if (ends[i] == start) continue;
                long skip = offset - start;
                long take = Math.min(remaining, ends[i] - offset);
                try (var batch = file.readRowGroup(i)) {
                    if (batch == null || batch.getRowCount() != ends[i] - start) {
                        throw new IOException("Unexpected row group " + i);
                    }
                    var reader = columns.getRecordReader(batch, new GroupRecordConverter(schema));
                    // parquet-java still decodes the prefix within the first matching group.
                    for (long row = 0; row < skip + take; row++) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                        var record = reader.read();
                        if (row >= skip) consumer.accept(record);
                    }
                }
                remaining -= take;
                offset += take;
            }
        }
        // A long export must not publish results from a changed file.
        checkedInput();
    }
}
