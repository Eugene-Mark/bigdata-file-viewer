package org.eugene.util;

import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.schema.MessageTypeParser;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public class CSVWriterTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static void writeCsv(Path target, List<String> columns, ViewerRows source, String delimiter,
                                 java.util.function.LongConsumer progress) throws IOException {
        var options = new RowExporter.Options(RowExporter.Format.CSV, 0, source.size(), columns, delimiter, true, false);
        RowExporter.write(target, source, columns, options, progress);
    }

    private Path destination() {
        return folder.getRoot().toPath().resolve("export.csv");
    }

    @Test
    public void exportsAllGroupsAfterReadingOnlyOnePage() throws Exception {
        var path = new org.apache.hadoop.fs.Path(folder.getRoot().toURI().resolve("orders.parquet"));
        var schema = MessageTypeParser.parseMessageType("message orders { required int64 id; }");
        var factory = new SimpleGroupFactory(schema);
        try (var writer = ExampleParquetWriter.builder(path).withType(schema)
                .withDictionaryEncoding(false).withRowGroupSize(8192L).withPageSize(1024).build()) {
            for (long i = 0; i < 5001; i++) writer.write(factory.newGroup().append("id", i));
        }
        var pages = new ParquetPages(path);
        assertTrue(pages.layout().groupCount() > 1);
        var source = ViewerRows.paged(pages);
        assertEquals(1, source.read(5000, 1000).size());
        var progress = new AtomicLong();
        writeCsv(destination(), List.of("id"), source, ",", progress::set);
        assertEquals(5001, progress.get());
        try (var reader = Files.newBufferedReader(destination())) {
            assertEquals("id", reader.readLine());
            for (int i = 0; i < 5001; i++) assertEquals(Integer.toString(i), reader.readLine());
            assertNull(reader.readLine());
        }
        assertThrows(IOException.class, () -> writeCsv(source.localFile(), List.of("id"), source, ",", n -> {}));
        assertEquals("0", source.read(0, 1).get(0).get(0));
    }

    @Test
    public void quotesHeadersAndValuesAndReplacesOnlyOnSuccess() throws Exception {
        Files.writeString(destination(), "old");
        var rows = ViewerRows.loaded(new org.apache.hadoop.fs.Path(folder.newFile("data.avro").toURI()),
                List.of(Arrays.asList("a\"b", "東京\n上海", null)));
        writeCsv(destination(), List.of("x;y", "z", "w"), rows, ";", n -> {});
        assertEquals("\"x;y\";z;w\r\n\"a\"\"b\";\"東京\n上海\";NULL\r\n", Files.readString(destination()));
    }

    @Test
    public void failedWriteKeepsOriginalAndDeletesPartialFile() throws Exception {
        Files.writeString(destination(), "original");
        var failure = new IOException("No space left on device");
        assertSame(failure, assertThrows(IOException.class, () -> RowExporter.publish(destination(), writer -> {
            writer.write("partial".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            writer.flush();
            throw failure;
        })));
        assertEquals("original", Files.readString(destination()));
        assertArrayEquals(new String[]{"export.csv"}, folder.getRoot().list());
    }

    @Test
    public void cancellationBeforePublishLeavesNoFile() {
        try {
            assertThrows(InterruptedIOException.class, () -> RowExporter.publish(destination(), writer -> {
                writer.write("partial".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                writer.flush();
                Thread.currentThread().interrupt();
            }));
        } finally {
            Thread.interrupted();
        }
        assertArrayEquals(new String[0], folder.getRoot().list());
    }
}
