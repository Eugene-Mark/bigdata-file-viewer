package org.eugene.generator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.avro.Schema;
import org.apache.avro.file.DataFileReader;
import org.apache.avro.generic.GenericDatumReader;
import org.apache.avro.generic.GenericRecord;
import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.hive.ql.exec.vector.BytesColumnVector;
import org.apache.hadoop.hive.ql.exec.vector.LongColumnVector;
import org.apache.orc.OrcFile;
import org.apache.parquet.avro.AvroParquetReader;
import org.apache.parquet.io.LocalInputFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class DataGeneratorTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static DataGenerator.Request request(String format, String mode, String value) {
        return DataGenerator.parse("--template", "order", "--format", format, mode, value);
    }

    @Test
    public void readsEveryOrderFromTenMegabyteFile() throws IOException {
        Path file = folder.getRoot().toPath().resolve("orders.parquet");
        long rows = DataGenerator.generate(file, request("parquet", "--size", "10MB"));
        assertTrue(Math.abs(Files.size(file) - 10_000_000) <= 500_000);
        try (var reader = AvroParquetReader.<GenericRecord>builder(new LocalInputFile(file)).build()) {
            long count = 0;
            GenericRecord row;
            while ((row = reader.read()) != null) {
                if (count == 0) {
                    assertEquals(List.of("orderId", "customerId", "productName", "quantity",
                            "priceCents", "status", "createdAtMillis"),
                            row.getSchema().getFields().stream().map(Schema.Field::name).toList());
                }
                assertEquals(++count, row.get("orderId"));
                assertTrue((int) row.get("quantity") > 0);
            }
            assertEquals(rows, count);
        }
    }

    @Test
    public void repeatsLogicalRecords() throws IOException {
        Path a = folder.getRoot().toPath().resolve("a.parquet");
        Path b = a.resolveSibling("b.parquet");
        long rows = DataGenerator.generate(a, request("parquet", "--size", "1MB"));
        assertEquals(rows, DataGenerator.generate(b, request("parquet", "--size", "1MB")));
        try (var first = AvroParquetReader.<GenericRecord>builder(new LocalInputFile(a)).build();
             var second = AvroParquetReader.<GenericRecord>builder(new LocalInputFile(b)).build()) {
            for (long i = 0; i < rows; i++) {
                GenericRecord row = first.read();
                assertNotNull(row);
                assertEquals(row, second.read());
            }
            assertNull(first.read());
            assertNull(second.read());
        }
    }

    @Test
    public void preservesExistingOutput() throws IOException {
        Path file = folder.newFile().toPath();
        Files.writeString(file, "existing");
        assertThrows(IOException.class, () -> DataGenerator.generate(file, request("parquet", "--size", "10MB")));
        assertEquals("existing", Files.readString(file));
    }

    @Test
    public void sizesAvroAndOrcAfterClosing() throws IOException {
        for (String format : List.of("avro", "orc")) {
            var request = request(format, "--size", "10MB");
            Path file = folder.getRoot().toPath().resolve(request.filename());
            long rows = DataGenerator.generate(file, request);
            assertTrue(Math.abs(Files.size(file) - 10_000_000) <= 500_000);
            if (format.equals("orc")) {
                try (var reader = openOrc(file)) {
                    assertEquals(rows, reader.getNumberOfRows());
                }
            } else {
                try (var reader = new DataFileReader<>(file.toFile(), new GenericDatumReader<GenericRecord>())) {
                    long count = 0;
                    while (reader.hasNext()) {
                        reader.next();
                        count++;
                    }
                    assertEquals(rows, count);
                }
            }
        }
    }

    private static org.apache.orc.Reader openOrc(Path file) throws IOException {
        return OrcFile.createReader(new org.apache.hadoop.fs.Path(file.toUri()),
                OrcFile.readerOptions(new Configuration()));
    }

    @Test
    public void identicalOrdersAcrossFormatsIncludingPartialBatches() throws IOException {
        for (int count : new int[]{1, 1024, 2051}) {
            Path dir = folder.newFolder().toPath();
            for (String format : List.of("parquet", "avro", "orc")) {
                var request = request(format, "--rows", Integer.toString(count));
                assertEquals(count, DataGenerator.generate(dir.resolve(request.filename()), request));
            }
            Path prefix = dir.resolve("order-" + count + "-rows");
            try (var parquet = AvroParquetReader.<GenericRecord>builder(
                         new LocalInputFile(Path.of(prefix + ".parquet"))).build();
                 var avro = new DataFileReader<>(Path.of(prefix + ".avro").toFile(),
                         new GenericDatumReader<GenericRecord>());
                 var orc = openOrc(Path.of(prefix + ".orc"));
                 var reader = orc.rows()) {
                assertEquals(avro.getSchema().getFields().stream().map(Schema.Field::name).toList(),
                        orc.getSchema().getFieldNames());
                var batch = orc.getSchema().createRowBatch();
                int seen = 0;
                while (reader.nextBatch(batch)) {
                    for (int i = 0; i < batch.size; i++) {
                        GenericRecord order = avro.next();
                        assertEquals(++seen, ((Long) order.get("orderId")).intValue());
                        assertEquals(order, parquet.read());
                        for (int col = 0; col < 7; col++) {
                            var column = batch.cols[col];
                            int index = column.isRepeating ? 0 : i;
                            assertTrue(column.noNulls || !column.isNull[index]);
                            if (column instanceof BytesColumnVector strings) {
                                assertEquals(order.get(col).toString(), strings.toString(index));
                            } else {
                                assertEquals(((Number) order.get(col)).longValue(),
                                        ((LongColumnVector) column).vector[index]);
                            }
                        }
                    }
                }
                assertEquals(count, seen);
                assertFalse(avro.hasNext());
                assertNull(parquet.read());
            }
        }
    }

    @Test
    public void rejectsUnsupportedArguments() {
        assertEquals(10_000_000, DataGenerator.parse("--size", "10MB", "--template", "order",
                "--format", "parquet").bytes());
        assertEquals(5_000_000_000L, request("orc", "--size", "5GB").bytes());
        for (String size : List.of("0MB", "-1MB", "1.5MB", "10", "10KB")) {
            assertThrows(IllegalArgumentException.class, () -> request("parquet", "--size", size));
        }
        for (String rows : List.of("0", "-1", "1.5", "1MB", "9223372036854775808")) {
            assertThrows(IllegalArgumentException.class, () -> request("avro", "--rows", rows));
        }
        assertThrows(IllegalArgumentException.class, () -> request("csv", "--size", "10MB"));
        assertThrows(IllegalArgumentException.class, () -> request("orc", "--seed", "42"));
        assertThrows(IllegalArgumentException.class, () -> DataGenerator.parse("--template", "order",
                "--format", "orc", "--size", "1MB", "--rows", "100"));
        assertThrows(IllegalArgumentException.class, () -> DataGenerator.parse("--template", "order",
                "--format", "parquet"));
    }
}
