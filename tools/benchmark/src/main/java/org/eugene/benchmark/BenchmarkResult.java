package org.eugene.benchmark;

import org.eugene.benchmark.BenchmarkWorker.Scenario;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.stream.Stream;

record BenchmarkResult(Path dir, String status, int exit, Properties fields) {
    static final String HEADER = "file,bytes,scenario,run,status,exit_code,rows,row_groups,first_ns,"
            + "first_1000_ns,load_ns,rows_per_second,checksum,peak_heap_bytes,gc_count,gc_ms,"
            + "last_sample_ns,heap_limit,jdk,os,arch,jfr,diagnostics";

    static BenchmarkResult read(Path dir, boolean completed, int exit) throws IOException {
        Properties fields = new Properties();
        Path trace = dir.resolve("metrics.csv");
        if (Files.exists(trace)) {
            // A killed worker can leave a partial final sample.
            try (var lines = Files.lines(trace)) {
                lines.skip(1).filter(line -> line.matches("[0-9]+(,[0-9]+){5}"))
                        .reduce((a, b) -> b).ifPresent(line -> {
                            String[] cells = line.split(",");
                            fields.setProperty("last_sample_ns", cells[0]);
                            fields.setProperty("rows", cells[1]);
                            fields.setProperty("peak", cells[3]);
                            fields.setProperty("gc_count", cells[4]);
                            fields.setProperty("gc_ms", cells[5]);
                        });
            }
        }
        String status;
        if (!completed) status = "TIMEOUT";
        else if (exit == BenchmarkWorker.OOM_EXIT) status = "OOM";
        else if (exit == 0 && Files.exists(dir.resolve("result.properties"))) {
            try (var in = Files.newInputStream(dir.resolve("result.properties"))) {
                fields.load(in);
            }
            status = "SUCCESS";
        } else status = "ERROR";
        return new BenchmarkResult(dir, status, exit, fields);
    }

    long loadNs() {
        return Long.parseLong(fields.getProperty("load_ns"));
    }

    String csv(Path file, Scenario scenario, int run, BenchmarkRunner.Options options) throws IOException {
        return Stream.of(file, Files.size(file), scenario, run, status, exit, fields.get("rows"),
                fields.get("groups"), fields.get("first_ns"), fields.get("first_1000_ns"),
                fields.get("load_ns"), fields.get("rows_per_second"), fields.get("checksum"),
                fields.get("peak"), fields.get("gc_count"), fields.get("gc_ms"), fields.get("last_sample_ns"),
                options.heap(), System.getProperty("java.version"), System.getProperty("os.name"),
                System.getProperty("os.arch"), options.jfr(), dir)
                .map(value -> value == null ? "" : "\"" + value.toString().replace("\"", "\"\"") + "\"")
                .collect(Collectors.joining(","));
    }
}
