package org.eugene.generator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.avro.Schema;
import org.apache.avro.generic.GenericRecord;
import org.apache.parquet.avro.AvroParquetReader;
import org.apache.parquet.io.LocalInputFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class DataGeneratorTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void readsEveryOrderFromTenMegabyteFile() throws IOException {
        Path file = folder.getRoot().toPath().resolve("orders.parquet");
        long rows = DataGenerator.generate(file, 10_000_000);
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
        long rows = DataGenerator.generate(a, 1_000_000);
        assertEquals(rows, DataGenerator.generate(b, 1_000_000));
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
        assertThrows(IOException.class, () -> DataGenerator.generate(file, 10_000_000));
        assertEquals("existing", Files.readString(file));
    }

    @Test
    public void rejectsUnsupportedArguments() {
        assertEquals("10MB", DataGenerator.parseSize("--size", "10MB", "--template", "order", "--format", "parquet"));
        for (String size : List.of("0MB", "-1MB", "1.5MB", "10", "10KB")) {
            assertThrows(IllegalArgumentException.class, () ->
                    DataGenerator.parseSize("--template", "order", "--format", "parquet", "--size", size));
        }
        assertThrows(IllegalArgumentException.class, () ->
                DataGenerator.parseSize("--template", "order", "--format", "orc", "--size", "10MB"));
        assertThrows(IllegalArgumentException.class, () -> DataGenerator.parseSize("--size"));
    }
}
