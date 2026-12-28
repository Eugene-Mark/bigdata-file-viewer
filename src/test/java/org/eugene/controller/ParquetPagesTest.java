package org.eugene.controller;

import org.apache.hadoop.fs.Path;
import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.schema.MessageTypeParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class ParquetPagesTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private ParquetPages sample(int rows) throws IOException {
        var schema = MessageTypeParser.parseMessageType("message orders { required int64 id; }");
        var factory = new SimpleGroupFactory(schema);
        var path = new Path(folder.getRoot().toURI().resolve("orders.parquet"));
        try (var writer = ExampleParquetWriter.builder(path).withType(schema).build()) {
            for (long id = 0; id < rows; id++) writer.write(factory.newGroup().append("id", id));
        }
        return new ParquetPages(path);
    }

    @Test
    public void gridDistinguishesMissingValuesFromLiteralNullText() throws IOException {
        var schema = MessageTypeParser.parseMessageType("message orders { optional binary note (UTF8); }");
        var factory = new SimpleGroupFactory(schema);
        var file = new Path(folder.getRoot().toURI().resolve("notes.parquet"));
        try (var writer = ExampleParquetWriter.builder(file).withType(schema).build()) {
            writer.write(factory.newGroup());
            writer.write(factory.newGroup().append("note", "NULL"));
        }
        var rows = ViewerRows.paged(new ParquetPages(file)).read(0, 2);
        assertNull(rows.get(0).get(0));
        assertEquals("NULL", rows.get(1).get(0));
    }

    @Test
    public void skipsEmptyGroupsAndUsesLongOffsets() {
        long[] ends = {0, 10, 10, 3_000_000_000L, 4_000_000_000L};
        assertEquals(1, ParquetPages.groupAt(ends, 0));
        assertEquals(3, ParquetPages.groupAt(ends, 10));
        assertEquals(3, ParquetPages.groupAt(ends, 2_999_999_999L));
        assertEquals(4, ParquetPages.groupAt(ends, 3_000_000_000L));
    }

    @Test
    public void emptyFileStillHasSchema() throws Exception {
        var pages = sample(0);
        assertEquals("id", pages.schema().getFieldName(0));
        assertEquals(0, pages.layout().rows());
        assertTrue(pages.read(0, 10).isEmpty());
        pages.forEachRow(row -> fail("Unexpected row"));
        assertThrows(IllegalArgumentException.class, () -> pages.read(1, 1));
    }

    @Test
    public void propagatesWriterFailureWithoutReadingMoreRows() throws Exception {
        var pages = sample(10);
        var calls = new AtomicInteger();
        var failure = new IOException("No space left on device");
        assertSame(failure, assertThrows(IOException.class, () -> pages.forEachRow(row -> {
            calls.incrementAndGet();
            throw failure;
        })));
        assertEquals(1, calls.get());
        assertEquals(List.of(List.of("9")), pages.read(9, 3));
    }

    @Test
    public void interruptsScanWithoutClearingCancellation() throws Exception {
        var pages = sample(10);
        var calls = new AtomicInteger();
        try {
            assertThrows(InterruptedIOException.class, () -> pages.forEachRow(row -> {
                calls.incrementAndGet();
                Thread.currentThread().interrupt();
            }));
            assertEquals(1, calls.get());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    public void rejectsChangedFileDuringAndAfterScan() throws Exception {
        var pages = sample(1);
        var path = java.nio.file.Path.of(pages.layout().source().path().toUri());
        assertThrows(IOException.class, () -> pages.forEachRow(row -> Files.write(path, new byte[]{0})));
        assertThrows(IOException.class, () -> pages.read(0, 1));
    }
}
