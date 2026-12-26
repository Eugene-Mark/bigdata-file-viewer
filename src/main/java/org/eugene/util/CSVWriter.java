package org.eugene.util;

import org.eugene.controller.ViewerRows;
import org.eugene.ui.Constants;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.LongConsumer;

public final class CSVWriter {
    private CSVWriter() {}

    public static void write(Path target, List<String> columns, ViewerRows source,
                             String delimiter, LongConsumer progress) throws IOException {
        if (delimiter.isEmpty() || delimiter.contains("\"") || delimiter.contains("\r") || delimiter.contains("\n")) {
            throw new IOException("Choose a nonempty delimiter without quotes or line breaks.");
        }
        Path input = source.localFile();
        if (input != null && Files.exists(target) && Files.isSameFile(input, target)) {
            throw new IOException("Choose a destination different from the source file.");
        }
        publish(target, writer -> {
            line(writer, columns, delimiter);
            long[] count = {0};
            source.forEachRow(row -> {
                checkCancelled();
                line(writer, row, delimiter);
                if (++count[0] % 1024 == 0) progress.accept(count[0]);
            });
            progress.accept(count[0]);
        });
    }

    private static void line(Writer out, List<String> fields, String delimiter) throws IOException {
        for (int i = 0; i < fields.size(); i++) {
            if (i != 0) out.write(delimiter);
            String value = fields.get(i);
            if (value == null) value = Constants.NULL;
            if (value.contains(delimiter) || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
                out.write('"');
                out.write(value.replace("\"", "\"\""));
                out.write('"');
            } else {
                out.write(value);
            }
        }
        out.write("\r\n");
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Export cancelled");
    }

    @FunctionalInterface
    interface Output {
        void write(Writer writer) throws IOException;
    }

    /** Publish only after flush and close succeed. Fail safely on filesystems without atomic move. */
    static void publish(Path target, Output output) throws IOException {
        Path temp = Files.createTempFile(target.toAbsolutePath().getParent(), ".bdf-export-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp)) {
                output.write(writer);
            }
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
