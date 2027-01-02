package org.eugene.util;

import org.eugene.core.parquet.ParquetCompression;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonWriter;
import org.eugene.controller.ExportRows;
import org.eugene.ui.Constants;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

public final class RowExporter {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    public enum Format {
        CSV("CSV", ".csv"), JSON("JSON", ".json"), JSONL("JSON Lines", ".jsonl"),
        XLSX("Excel", ".xlsx"), PARQUET("Parquet", ".parquet");

        public final String label;
        public final String extension;

        Format(String label, String extension) {
            this.label = label;
            this.extension = extension;
        }

        @Override public String toString() { return label + " (" + extension + ")"; }
    }

    public record Options(Format format, long offset, long count, List<String> columns,
                          String delimiter, boolean header, boolean pretty, ParquetCompression compression) {
        public Options(Format format, long offset, long count, List<String> columns,
                       String delimiter, boolean header, boolean pretty) {
            this(format, offset, count, columns, delimiter, header, pretty, ParquetCompression.SNAPPY);
        }

        public Options {
            columns = List.copyOf(columns);
        }
    }

    private RowExporter() {}

    public static long excelSheets(long rows) {
        return 1 + Math.max(0, rows - 1) / ExcelWriter.ROWS_PER_SHEET;
    }

    public static void write(Path target, ExportRows source, List<String> schema, Options options,
                             LongConsumer progress) throws IOException {
        if (options.offset < 0 || options.count < 0 || options.offset > source.size() - options.count) {
            throw new IOException("Invalid row range.");
        }
        if (options.format == Format.XLSX) ExcelWriter.validateColumns(options.columns);
        if (options.columns.isEmpty() || !schema.containsAll(options.columns)) {
            throw new IOException("Select at least one valid column.");
        }
        Path input = source.localFile();
        if (input != null && Files.exists(target) && Files.isSameFile(input, target)) {
            throw new IOException("Choose a destination different from the source file.");
        }
        if (options.format == Format.PARQUET) {
            publishFile(target, temp -> {
                source.writeParquet(temp.toRealPath(), options.offset, options.count, options.columns, options.compression);
                progress.accept(options.count);
            });
            return;
        }
        publish(target, stream -> {
            var tracker = new Progress(progress);
            if (options.format == Format.XLSX) {
                ExcelWriter.write(stream, source, options, tracker::written);
            } else {
                try (var writer = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
                    switch (options.format) {
                        case CSV -> csv(writer, source, schema, options, tracker);
                        case JSON, JSONL -> json(writer, source, options, tracker);
                        default -> throw new IOException("Unsupported format " + options.format);
                    }
                }
            }
            if (tracker.rows != options.count) throw new IOException("Row count changed. Reopen the file.");
            progress.accept(tracker.rows);
        });
    }

    private static final class Progress {
        private final LongConsumer update;
        private long rows;

        Progress(LongConsumer update) { this.update = update; }

        void written() throws IOException {
            checkCancelled();
            if (++rows % 1024 == 0) update.accept(rows);
        }
    }

    private static void json(Writer out, ExportRows source, Options options, Progress progress) throws IOException {
        boolean lines = options.format == Format.JSONL;
        var json = new JsonWriter(out);
        if (lines) {
            // Allow multiple top-level values, separated explicitly by a newline.
            json.setLenient(true);
        } else {
            if (options.pretty) json.setIndent("  ");
            json.beginArray();
        }
        source.scanTyped(options.offset, options.count, options.columns, row -> {
            JSON.toJson(row, Map.class, json);
            if (lines) out.write('\n');
            progress.written();
        });
        if (!lines) json.endArray();
    }

    private static void csv(Writer out, ExportRows source, List<String> schema, Options options, Progress progress)
            throws IOException {
        String delimiter = options.delimiter;
        if (delimiter.isEmpty() || delimiter.contains("\"") || delimiter.contains("\r") || delimiter.contains("\n")) {
            throw new IOException("Choose a nonempty delimiter without quotes or line breaks.");
        }
        int[] indexes = options.columns.stream().mapToInt(schema::indexOf).toArray();
        if (options.header) line(out, schema, indexes, delimiter);
        source.scanDisplay(options.offset, options.count, row -> {
            line(out, row, indexes, delimiter);
            progress.written();
        });
    }

    private static void line(Writer out, List<String> row, int[] indexes, String delimiter) throws IOException {
        for (int i = 0; i < indexes.length; i++) {
            if (i != 0) out.write(delimiter);
            cell(out, row.get(indexes[i]), delimiter);
        }
        out.write("\r\n");
    }

    private static void cell(Writer out, String value, String delimiter) throws IOException {
        boolean literalNull = Constants.NULL.equals(value);
        if (value == null) value = Constants.NULL;
        if (literalNull || value.contains(delimiter) || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            out.write('"');
            out.write(value.replace("\"", "\"\""));
            out.write('"');
        } else {
            out.write(value);
        }
    }

    static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Export cancelled");
    }

    @FunctionalInterface
    interface Output {
        void write(OutputStream stream) throws IOException;
    }

    /** Publish only after flush and close succeed. Fail safely on filesystems without atomic move. */
    static void publish(Path target, Output output) throws IOException {
        publishFile(target, file -> {
            try (var stream = Files.newOutputStream(file)) {
                output.write(stream);
            }
        });
    }

    private static void publishFile(Path target, ExportRows.Sink<Path> output) throws IOException {
        checkCancelled();
        Path temp = Files.createTempFile(target.toAbsolutePath().getParent(), ".bdf-export-", ".tmp");
        try {
            output.write(temp);
            checkCancelled();
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }
}
