package org.eugene.util;

import com.google.gson.JsonParser;
import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.io.api.Binary;
import org.apache.parquet.schema.MessageTypeParser;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.eugene.util.RowExporter.Format;
import org.eugene.util.RowExporter.Options;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;

import static org.junit.Assert.*;

public class JsonExportTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private static final String TEXT = "東京 \"quoted\"\n上海\\test";
    private List<String> columns;
    private ViewerRows rows;

    private void sample(int size) throws IOException {
        var path = new org.apache.hadoop.fs.Path(folder.getRoot().toURI().resolve("events.parquet"));
        var schema = MessageTypeParser.parseMessageType("""
                message events {
                  required int64 id;
                  optional binary title (UTF8);
                  optional int64 amount (DECIMAL(18,2));
                  optional int96 created;
                  optional int64 utc (TIMESTAMP(MICROS,true));
                  optional int64 local (TIMESTAMP(NANOS,false));
                  optional binary bytes;
                  optional group detail { required boolean paid; }
                  optional group tags (LIST) { repeated group list { optional int32 element; } }
                  optional group codes (MAP) {
                    repeated group key_value { required int32 key; optional binary value (UTF8); }
                  }
                  optional group labels (MAP) {
                    repeated group key_value { required binary key (UTF8); optional int32 value; }
                  }
                }
                """);
        var factory = new SimpleGroupFactory(schema);
        try (var writer = ExampleParquetWriter.builder(path).withType(schema)
                .withRowGroupSize(8192L).withPageSize(1024).withDictionaryEncoding(false).build()) {
            for (int i = 0; i < size; i++) {
                var row = factory.newGroup().append("id", (long) i);
                if (i == 0) {
                    row.append("title", TEXT).append("amount", 123456789012345678L)
                            .append("created", Binary.fromConstantByteArray(HexFormat.of().parseHex("152d5953322900008c3d2500")))
                            .append("utc", -1L).append("local", 1L)
                            .append("bytes", Binary.fromConstantByteArray(new byte[]{0, -1}));
                    row.addGroup("detail").append("paid", true);
                    var tags = row.addGroup("tags");
                    tags.addGroup("list").append("element", 7);
                    tags.addGroup("list");
                    row.addGroup("codes").addGroup("key_value").append("key", 3).append("value", "three");
                    row.addGroup("labels").addGroup("key_value").append("key", "a").append("value", 5);
                }
                writer.write(row);
            }
        }
        columns = schema.getFields().stream().map(field -> field.getName()).toList();
        rows = ViewerRows.paged(new ParquetPages(path));
    }

    private Path output() {
        return folder.getRoot().toPath().resolve("out");
    }

    private String export(Format format, long start, long count, List<String> selected) throws IOException {
        var options = new Options(format, start, count, selected, ";", false, true);
        RowExporter.write(output(), rows, columns, options, n -> {});
        return Files.readString(output());
    }

    @Test
    public void keepsTypesNullsAndEscapingInBothFormats() throws Exception {
        sample(2);
        String pretty = export(Format.JSON, 0, 2, columns);
        assertTrue(pretty.startsWith("[\n  {"));
        var array = JsonParser.parseString(pretty).getAsJsonArray();
        var first = array.get(0).getAsJsonObject();
        assertEquals(TEXT, first.get("title").getAsString());
        assertEquals("1234567890123456.78", first.get("amount").toString());
        assertEquals("1970-01-01 12:34:56.123456789", first.get("created").getAsString());
        assertEquals("1969-12-31T23:59:59.999999Z", first.get("utc").getAsString());
        assertEquals("1970-01-01T00:00:00.000000001", first.get("local").getAsString());
        assertEquals("00ff", first.get("bytes").getAsString());
        assertEquals("{\"paid\":true}", first.get("detail").toString());
        assertEquals("[7,null]", first.get("tags").toString());
        assertEquals("[{\"key\":3,\"value\":\"three\"}]", first.get("codes").toString());
        assertEquals("{\"a\":5}", first.get("labels").toString());
        assertTrue(array.get(1).getAsJsonObject().get("title").isJsonNull());
        var lines = export(Format.JSONL, 0, 2, columns).lines().toList();
        assertEquals(2, lines.size());
        for (int i = 0; i < 2; i++) assertEquals(array.get(i), JsonParser.parseString(lines.get(i)));
    }

    @Test
    public void emptyFormats() throws Exception {
        sample(0);
        assertEquals("[]", export(Format.JSON, 0, 0, columns));
        assertEquals("", export(Format.JSONL, 0, 0, columns));
    }

    @Test
    public void exportsSelectedColumnsAcrossGroupBoundaryAndOnLastPage() throws Exception {
        sample(3001);
        var groups = new ParquetPages(new org.apache.hadoop.fs.Path(rows.localFile().toUri()));
        assertTrue(groups.layout().groupCount() > 1);
        var ids = List.of("id");
        var lines = export(Format.JSONL, 1, 3000, ids).lines().toList();
        assertEquals(3000, lines.size());
        for (int i = 0; i < lines.size(); i++) assertEquals("{\"id\":" + (i + 1) + "}", lines.get(i));
        assertEquals("[{\"id\":3000}]", JsonParser.parseString(export(Format.JSON, 3000, 1, ids)).toString());
        assertEquals(TEXT.replace("\"", "\"\"").transform(s -> "\"" + s + "\";0\r\n"),
                export(Format.CSV, 0, 1, List.of("title", "id")));
    }

    @Test
    public void cancellationAndInputProtection() throws Exception {
        sample(2);
        var options = new Options(Format.JSON, 0, 2, columns, ",", true, false);
        assertThrows(IOException.class, () -> RowExporter.write(rows.localFile(), rows, columns, options, n -> {}));
        Files.writeString(output(), "original");
        try {
            assertThrows(IOException.class, () -> RowExporter.write(output(), rows, columns, options,
                    n -> Thread.currentThread().interrupt()));
        } finally {
            Thread.interrupted();
        }
        assertEquals("original", Files.readString(output()));
        try (var files = Files.list(folder.getRoot().toPath())) {
            assertFalse(files.anyMatch(f -> f.getFileName().toString().startsWith(".bdf-export-")));
        }
    }
}
