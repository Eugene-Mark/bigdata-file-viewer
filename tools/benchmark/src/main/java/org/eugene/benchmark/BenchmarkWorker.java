package org.eugene.benchmark;

import org.apache.hadoop.fs.Path;
import org.eugene.controller.ParquetDataParser;
import org.eugene.core.parquet.ParquetReader;

import java.io.IOException;
import java.lang.ref.Reference;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

final class BenchmarkWorker {
    enum Scenario { READ_ONLY, CONVERT, MATERIALIZE }
    static final int OOM_EXIT = 42;
    private volatile long rows;
    private long start;
    private long first;
    private long thousand;
    private long checksum;

    public static void main(String[] args) throws IOException {
        try {
            new BenchmarkWorker().run(java.nio.file.Path.of(args[0]), Scenario.valueOf(args[1]));
        } catch (OutOfMemoryError oom) {
            // The runner owns the report. Avoid allocating an exception report on an exhausted heap.
            System.exit(OOM_EXIT);
        }
    }

    private void recordRow() {
        if (++rows == 1) first = System.nanoTime() - start;
        if (rows == 1000) thousand = System.nanoTime() - start;
    }

    private void run(java.nio.file.Path input, Scenario scenario) throws IOException {
        Path file = new Path(input.toUri());
        List<List<String>> retained = new ArrayList<>();
        ParquetReader.Result result;
        long elapsed;
        try (var sampler = new MemorySampler(java.nio.file.Path.of("metrics.csv"), () -> rows)) {
            sampler.start();
            start = System.nanoTime();
            if (scenario == Scenario.READ_ONLY) {
                result = new ParquetReader().readWithFooter(file, group -> recordRow());
            } else {
                result = ParquetDataParser.readRows(file, values -> {
                    if (scenario == Scenario.MATERIALIZE) retained.add(values);
                    // Consume converted data in both scenarios, including nulls.
                    checksum = 31 * checksum + values.hashCode();
                    recordRow();
                });
            }
            elapsed = System.nanoTime() - start;
        }
        Reference.reachabilityFence(retained);
        if (rows != result.layout().rows()) throw new IOException("Footer row count mismatch");

        Properties out = new Properties();
        out.setProperty("rows", Long.toString(rows));
        out.setProperty("groups", Integer.toString(result.layout().groupCount()));
        if (rows > 0) out.setProperty("first_ns", Long.toString(first));
        if (rows >= 1000) out.setProperty("first_1000_ns", Long.toString(thousand));
        out.setProperty("load_ns", Long.toString(elapsed));
        out.setProperty("rows_per_second", Long.toString(Math.round(rows * 1e9 / elapsed)));
        if (scenario != Scenario.READ_ONLY) out.setProperty("checksum", Long.toString(checksum));
        try (var stream = Files.newOutputStream(java.nio.file.Path.of("result.properties"))) {
            out.store(stream, null);
        }
    }
}
