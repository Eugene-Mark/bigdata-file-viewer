package org.eugene.core.parquet.filter;

import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.io.api.Binary;
import org.apache.parquet.schema.MessageTypeParser;
import org.duckdb.DuckDBDriver;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.*;

public class DuckDbFilterEngineTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private Path parquet(String select) throws Exception {
        Path file = temp.newFolder("part=one").toPath().resolve("user's data.parquet");
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("COPY (" + select + ") TO '" + file.toString().replace("'", "''") + "' (FORMAT PARQUET)");
        }
        return file;
    }

    @Test public void limitsMatchesInFileOrderAndDetachesRows() throws Exception {
        Path file = parquet("SELECT i AS id, i+1 AS file_row_number FROM range(500) t(i)");
        DuckDbFilterEngine.Preview preview;
        var engine = new DuckDbFilterEngine(file);
        try (engine) {
            assertEquals(100, engine.preview("TRUE").rows().size());
            assertTrue(engine.preview("FALSE").rows().isEmpty());
            preview = engine.preview("id % 2 = 1 AND id BETWEEN 11 AND 490");
            assertTrue(engine.preview("id > 999").rows().isEmpty());
            assertEquals(List.of(List.of("499", "500")), engine.preview("id = 499").rows());
        }
        assertEquals(List.of("id", "file_row_number"), preview.columns());
        assertEquals(100, preview.rows().size());
        assertEquals(List.of("11", "12"), preview.rows().get(0));
        assertEquals(List.of("209", "210"), preview.rows().get(99));
        assertThrows(SQLException.class, () -> engine.preview("id = 1"));
    }

    @Test public void filtersBeforeFormattingAndTreatsDivisionByZeroAsNull() throws Exception {
        Path file = parquet("""
                SELECT * FROM (VALUES (121,200,'Paid'), (120,200,'Paid'), (100,0,'Paid'),
                (100,NULL,'Paid'), (140,200,'Void')) t(tip_amount,fare_amount,"Order Status")
                """);
        try (var engine = new DuckDbFilterEngine(file)) {
            assertEquals(List.of(List.of("121","200","Paid")), engine.preview(
                    "(tip_amount * 100) / fare_amount > 60 AND \"Order Status\" LIKE 'P%'").rows());
            assertEquals(1, engine.preview("tip_amount * 100 / NULLIF(fare_amount, 0) > 60 "
                    + "AND \"Order Status\" = 'Paid'").rows().size());
            assertEquals(2, engine.preview("fare_amount IS NULL OR "
                    + "NOT (tip_amount IN (120,121,140) OR fare_amount > 0)").rows().size());
        }
    }

    @Test public void preservesTypesAndQuotedNames() throws Exception {
        Path file = parquet("""
                SELECT 12.3400::DECIMAL(10,4) AS "a""b", NULL::VARCHAR AS missing, 'NULL' AS txt,
                       TIMESTAMPTZ '2024-01-01 08:00:00.123456+08' AS ts, [1,NULL] AS nums,
                       {'x':42} AS obj, MAP(['a'],[3]) AS m, from_hex('00ff') AS bytes
                """);
        try (var engine = new DuckDbFilterEngine(file)) {
            var result = engine.preview("\"a\"\"b\" = 12.34 AND missing IS NULL AND obj.x = 42 AND nums[1]=1 "
                    + "AND ts >= DATE '2024-01-01'");
            assertEquals(java.util.Arrays.asList("12.3400", null, "NULL", "2024-01-01 00:00:00.123456+00",
                    "[1,null]", "{\"x\":42}", "{\"a\":3}", "00ff"), result.rows().get(0));
        }
    }

    @Test public void usesDuckDbMicrosecondsForInt96() throws Exception {
        Path file = temp.getRoot().toPath().resolve("legacy.parquet");
        var schema = MessageTypeParser.parseMessageType("message event { required int96 ts; }");
        try (var writer = ExampleParquetWriter.builder(new org.apache.hadoop.fs.Path(file.toUri()))
                .withType(schema).build()) {
            // INT96 stores nanoseconds since midnight and the Julian day number.
            byte[] bytes = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                    .putLong(123456789L).putInt(2460311).array();
            writer.write(new SimpleGroupFactory(schema).newGroup().append("ts", Binary.fromConstantByteArray(bytes)));
        }
        try (var engine = new DuckDbFilterEngine(file)) {
            assertTrue(engine.preview("ts > TIMESTAMP '2024-01-01 00:00:00.123456'").rows().isEmpty());
            assertEquals(List.of(List.of("2024-01-01 00:00:00.123456")),
                    engine.preview("ts = TIMESTAMP '2024-01-01 00:00:00.123456'").rows());
        }
    }

    @Test public void rejectsInvalidInputAndRecovers() throws Exception {
        Path file = parquet("SELECT 7 AS id, 'a;--' AS txt");
        try (var engine = new DuckDbFilterEngine(file)) {
            for (String condition : List.of(" ", "WHERE id=7", "id >", "missing=7", "id='bad'",
                    "id=7); SELECT (1", "true) UNION SELECT 1, ('a'", "true) ORDER BY (id",
                    "EXISTS (SELECT 1)", "id IN (SELECT 7)", "random() > 0", "current_setting('threads')='2'",
                    "read_blob('other.parquet') IS NOT NULL", "a".repeat(8193))) {
                assertThrows(condition, SQLException.class, () -> engine.preview(condition));
            }
            assertEquals(1, engine.preview("txt = 'a;--'").rows().size());
        }
    }

    @Test public void rejectsInvalidFiles() throws Exception {
        assertThrows(IOException.class, () -> new DuckDbFilterEngine(temp.getRoot().toPath()));
        assertThrows(SQLException.class, () -> new DuckDbFilterEngine(temp.newFile().toPath()));
    }
}
