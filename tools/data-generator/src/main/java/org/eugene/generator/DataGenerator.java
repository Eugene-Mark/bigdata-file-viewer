package org.eugene.generator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.hadoop.ParquetFileWriter;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.apache.parquet.io.LocalOutputFile;

public final class DataGenerator {
    private static final String USAGE = "Usage: --template order --format parquet --size 10MB";
    private static final int MAX_ATTEMPTS = 4;
    private static final Schema ORDER = SchemaBuilder.record("Order").fields()
            .requiredLong("orderId")
            .requiredLong("customerId")
            .requiredString("productName")
            .requiredInt("quantity")
            .requiredInt("priceCents")
            .requiredString("status")
            .requiredLong("createdAtMillis")
            .endRecord();
    private static final String[] PRODUCTS = {"Keyboard", "Mouse", "Monitor", "Laptop", "Headset"};
    private static final String[] STATUSES = {"PAID", "SHIPPED", "CANCELLED", "PENDING"};

    public static void main(String[] args) {
        try {
            String size = parseSize(args);
            long bytes = Math.multiplyExact(Long.parseLong(size.substring(0, size.length() - 2)),
                    size.endsWith("GB") ? 1_000_000_000L : 1_000_000L);
            Path output = Path.of("order-" + size + ".parquet");
            long rows = generate(output, bytes);
            System.out.printf("Output: %s%nTarget: %d bytes%nActual: %d bytes%nRows: %d%n",
                    output, bytes, Files.size(output), rows);
        } catch (IOException | IllegalArgumentException | ArithmeticException e) {
            System.err.println("Generation failed: " + e.getMessage());
            System.exit(1);
        }
    }

    static String parseSize(String... args) {
        if (args.length != 6) {
            throw new IllegalArgumentException(USAGE);
        }
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            options.put(args[i], args[i + 1]);
        }
        String size = options.getOrDefault("--size", "");
        if (!"order".equals(options.get("--template")) || !"parquet".equals(options.get("--format"))
                || !size.matches("[1-9][0-9]*(MB|GB)")) {
            throw new IllegalArgumentException(USAGE);
        }
        return size;
    }

    static long generate(Path output, long target) throws IOException {
        if (Files.exists(output)) {
            throw new IOException("File already exists: " + output);
        }
        Path temp = Files.createTempFile(output.toAbsolutePath().getParent(), ".orders-", ".tmp");
        try {
            // Start with a small sample. Measure after close to include the footer and compression.
            long rows = 40_000;
            long actual = 0;
            for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
                writeOrders(temp, rows);
                actual = Files.size(temp);
                if (Math.abs(actual - target) <= target / 20) {
                    Files.move(temp, output);
                    return rows;
                }
                rows = Math.max(1, Math.round(rows * (double) target / actual));
            }
            throw new IOException("Missed 5% tolerance for " + target + " bytes, last size " + actual);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void writeOrders(Path file, long rows) throws IOException {
        Random random = new Random(42);
        try (var writer = AvroParquetWriter.<GenericRecord>builder(new LocalOutputFile(file))
                .withSchema(ORDER)
                .withWriteMode(ParquetFileWriter.Mode.OVERWRITE)
                .withCompressionCodec(CompressionCodecName.SNAPPY)
                .withRowGroupSize(8L * 1024 * 1024)
                .build()) {
            for (long id = 1; id <= rows; id++) {
                GenericRecord order = new GenericData.Record(ORDER);
                order.put("orderId", id);
                order.put("customerId", 1L + random.nextInt(100_000));
                order.put("productName", PRODUCTS[random.nextInt(PRODUCTS.length)]);
                order.put("quantity", 1 + random.nextInt(10));
                order.put("priceCents", 100 + random.nextInt(200_000));
                order.put("status", STATUSES[random.nextInt(STATUSES.length)]);
                order.put("createdAtMillis", 1_704_067_200_000L + random.nextLong(31_536_000_000L));
                writer.write(order);
            }
        }
    }
}
