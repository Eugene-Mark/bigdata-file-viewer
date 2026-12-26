package org.eugene;

import com.google.gson.JsonParser;
import org.apache.hadoop.fs.Path;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.hadoop.util.HadoopInputFile;
import org.apache.parquet.io.api.Binary;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.MessageTypeParser;
import org.apache.parquet.schema.Types;
import org.eugene.controller.ParquetDataParser;
import org.eugene.controller.ParquetPages;
import org.eugene.core.parquet.ParquetReader;
import org.eugene.model.CommonData;
import org.eugene.persistent.VirtualDB;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.List;

import static org.apache.parquet.schema.PrimitiveType.PrimitiveTypeName.INT64;
import static org.junit.Assert.*;

public class ParquetTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private Path file() {
        return new Path(folder.getRoot().toURI().resolve("orders.parquet"));
    }

    private CommonData parse(Path path) {
        assertTrue(new ParquetDataParser().parseData(path));
        return VirtualDB.getInstance().getCommonData();
    }

    @Test
    public void readsBundledSample() throws Exception {
        CommonData data = parse(new Path(getClass().getResource("/sample.parquet").toURI()));
        assertEquals(24_000, data.getData().size());
        var layout = VirtualDB.getInstance().getTableMeta().getParquetLayout();
        assertEquals(24_000, layout.rows());
        assertEquals(22, layout.columns());
        var raw = layout.source().read();
        assertEquals(2628, raw.bytes());
        assertEquals("SNAPPY", raw.metadata().row_groups.get(0).columns.get(0).meta_data.codec.name());
        assertEquals(1, layout.preview().size());
        assertEquals(1, layout.preview().get(0).firstRow());
        assertEquals("long", data.getColumnToType().get("i_item_sk"));
        assertEquals("double", data.getColumnToType().get("i_current_price"));
        assertEquals(List.of("1", "AAAAAAAABAAAAAAA", "1997-10-27", ""),
                data.getData().get(0).subList(0, 4));
    }

    @Test
    public void keepsOriginalColumnNamesInTableAndSchema() throws Exception {
        List<String> names = List.of("First Name", "order-id", "user:name", "2024_revenue", "a.b", "a\"b");
        var builder = Types.buildMessage();
        for (String name : names) {
            builder.required(INT64).named(name);
        }
        MessageType schema = builder.named("orders");
        Group row = new SimpleGroupFactory(schema).newGroup();
        for (int i = 0; i < names.size(); i++) {
            row.add(i, (long) i);
        }
        try (var writer = ExampleParquetWriter.builder(file()).withType(schema).build()) {
            writer.write(row);
        }
        CommonData data = parse(file());
        assertEquals(names, List.copyOf(data.getColumnToType().keySet()));
        assertEquals(List.of("0", "1", "2", "3", "4", "5"), data.getData().get(0));
        var fields = JsonParser.parseString(data.getSchema()).getAsJsonObject().getAsJsonArray("fields");
        for (int i = 0; i < names.size(); i++) {
            assertEquals(names.get(i), fields.get(i).getAsJsonObject().get("name").getAsString());
        }
    }

    @Test
    public void readsAllRowGroupsInOrder() throws Exception {
        MessageType schema = Types.buildMessage().required(INT64).named("id").named("orders");
        var factory = new SimpleGroupFactory(schema);
        try (var writer = ExampleParquetWriter.builder(file()).withType(schema)
                .withExtraMetaData(java.util.Map.of("source", "orders\n2026"))
                .withDictionaryEncoding(false).withRowGroupSize(8192L).withPageSize(1024).build()) {
            for (long i = 0; i < 10000; i++) {
                writer.write(factory.newGroup().append("id", i));
            }
        }
        var reader = new ParquetReader();
        try (var input = ParquetFileReader.open(HadoopInputFile.fromPath(file(), reader.getConfiguration()))) {
            assertTrue(input.getRowGroups().size() > 1);
        }
        var rows = parse(file()).getData();
        assertEquals(10000, rows.size());
        var layout = VirtualDB.getInstance().getTableMeta().getParquetLayout();
        var raw = layout.source().read().metadata();
        assertTrue(raw.key_value_metadata.stream().anyMatch(pair ->
                pair.key.equals("source") && pair.value.equals("orders\n2026")));
        assertEquals(raw.row_groups.size(), layout.groupCount());
        assertTrue(layout.groupCount() > 5);
        assertEquals(4, layout.preview().size());
        var last = layout.preview().get(3);
        assertEquals(layout.groupCount(), last.number());
        assertEquals(layout.rows(), last.firstRow() + last.rows() - 1);
        assertTrue(last.compressedBytes() > 0);

        var pages = new ParquetPages(file());
        int boundary = Math.toIntExact(layout.preview().get(0).rows());
        assertEquals(rows.subList(9993, 10000), pages.read(9993, 1000));
        assertEquals(rows.subList(boundary - 1, boundary + 2), pages.read(boundary - 1, 3));
        assertEquals(rows.subList(boundary, boundary + 10), pages.read(boundary, 10));
        assertEquals(rows.subList(0, 2000), pages.read(0, 2000));
        assertTrue(pages.read(10000, 1).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> pages.read(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> pages.read(0, 0));
        var count = new java.util.concurrent.atomic.AtomicLong();
        pages.forEachRow(record -> assertEquals(count.getAndIncrement(), record.getLong(0, 0)));
        assertEquals(rows.size(), count.get());
        for (int i = 0; i < rows.size(); i++) {
            assertEquals(Integer.toString(i), rows.get(i).get(0));
        }
    }

    @Test
    public void readsInt96TimestampsInTopLevelAndNestedFields() throws Exception {
        var schema = MessageTypeParser.parseMessageType("""
                message events {
                  optional int96 created_at;
                  optional group detail { required int96 updated_at; }
                }
                """);
        var factory = new SimpleGroupFactory(schema);
        var hex = java.util.HexFormat.of();
        var row = factory.newGroup().append("created_at",
                Binary.fromConstantByteArray(hex.parseHex("000000000000000075832500")));
        row.addGroup("detail").append("updated_at",
                Binary.fromConstantByteArray(hex.parseHex("152d5953322900008c3d2500")));
        try (var writer = ExampleParquetWriter.builder(file()).withType(schema).build()) {
            writer.write(row);
            writer.write(factory.newGroup());
        }
        var data = parse(file());
        assertEquals("timestamp", data.getColumnToType().get("created_at"));
        assertTrue(data.getSchema().contains("INT96"));
        assertEquals("2019-01-01 00:00:00", data.getData().get(0).get(0));
        assertEquals("1970-01-01 12:34:56.123456789", JsonParser.parseString(data.getData().get(0).get(1))
                .getAsJsonObject().get("updated_at").getAsString());
        assertEquals(List.of("NULL", "NULL"), data.getData().get(1));
    }

    @Test
    public void preservesInvalidInt96BytesAndFixedDecimals() throws Exception {
        MessageType schema = MessageTypeParser.parseMessageType("""
                message orders {
                  required int96 event_time;
                  required fixed_len_byte_array(4) amount (DECIMAL(8,2));
                }
                """);
        Group row = new SimpleGroupFactory(schema).newGroup()
                .append("event_time", Binary.fromConstantByteArray(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}))
                .append("amount", Binary.fromConstantByteArray(new byte[]{0, 0, 0, 120}));
        try (var writer = ExampleParquetWriter.builder(file()).withType(schema).build()) {
            writer.write(row);
        }
        assertEquals(List.of("0102030405060708090a0b0c", "1.20"), parse(file()).getData().get(0));
    }

    @Test
    public void handlesNestedValuesNullsAndBinary() throws Exception {
        MessageType schema = MessageTypeParser.parseMessageType("""
                message orders {
                  optional binary payload;
                  optional int64 price (DECIMAL(12,2));
                  optional group customer { optional binary name (UTF8); }
                  optional group tags (LIST) {
                    repeated group list { optional binary element (UTF8); }
                  }
                  optional group other (LIST) {
                    repeated group list { optional int32 element; }
                  }
                  optional group attributes (MAP) {
                    repeated group key_value { required binary key (UTF8); optional int32 value; }
                  }
                  repeated int32 ids;
                }
                """);
        var factory = new SimpleGroupFactory(schema);
        Group row = factory.newGroup().append("payload", Binary.fromConstantByteArray(new byte[]{0, -1}))
                .append("price", -1234L);
        row.addGroup("customer").append("name", "Ada");
        Group tags = row.addGroup("tags");
        tags.addGroup("list").append("element", "new");
        tags.addGroup("list");
        row.addGroup("other");
        row.addGroup("attributes").addGroup("key_value").append("key", "qty").append("value", 5);
        row.append("ids", 1).append("ids", 2);
        try (var writer = ExampleParquetWriter.builder(file()).withType(schema).build()) {
            writer.write(row);
            writer.write(factory.newGroup());
        }
        var rows = parse(file()).getData();
        var pages = new ParquetPages(file());
        assertEquals(rows, pages.read(0, 2));
        pages.scan(0, 1, record -> {
            assertArrayEquals(new byte[]{0, -1}, record.getBinary("payload", 0).getBytes());
            assertEquals(-1234L, record.getLong("price", 0));
            assertEquals(2, record.getFieldRepetitionCount("ids"));
        });
        assertEquals(List.of("00ff", "-12.34", "{\"name\":\"Ada\"}", "[\"new\",null]", "[]",
                "{\"qty\":5}", "[1,2]"), rows.get(0));
        assertEquals(List.of("NULL", "NULL", "NULL", "NULL", "NULL", "NULL", "[]"), rows.get(1));
    }
}
