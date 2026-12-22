package org.eugene.generator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.file.CodecFactory;
import org.apache.avro.file.DataFileWriter;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.RawLocalFileSystem;
import org.apache.hadoop.hive.ql.exec.vector.BytesColumnVector;
import org.apache.hadoop.hive.ql.exec.vector.LongColumnVector;
import org.apache.orc.CompressionKind;
import org.apache.orc.OrcFile;
import org.apache.orc.TypeDescription;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.hadoop.ParquetFileWriter;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.apache.parquet.io.LocalOutputFile;

public final class DataGenerator {
    private static final String USAGE =
            "Usage: --template order --format parquet|avro|orc (--size 10MB | --rows 1000000)";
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

    record Request(String format, long rows, long bytes, String label) {
        String filename() {
            return "order-" + label + "." + format;
        }
    }

    public static void main(String[] args) {
        try {
            Request request = parse(args);
            Path output = Path.of(request.filename());
            long rows = generate(output, request);
            String target = request.rows() > 0 ? request.rows() + " rows" : request.bytes() + " bytes";
            System.out.printf("Output: %s%nTarget: %s%nActual: %d bytes%nRows: %d%n",
                    output, target, Files.size(output), rows);
        } catch (IOException | IllegalArgumentException | ArithmeticException e) {
            System.err.println("Generation failed: " + e.getMessage());
            System.exit(1);
        }
    }

    static Request parse(String... args) {
        if (args.length != 6) {
            throw new IllegalArgumentException(USAGE);
        }
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            options.put(args[i], args[i + 1]);
        }
        String format = options.getOrDefault("--format", "");
        if (!"order".equals(options.get("--template")) || !Set.of("parquet", "avro", "orc").contains(format)) {
            throw new IllegalArgumentException(USAGE);
        }
        String rows = options.getOrDefault("--rows", "");
        if (rows.matches("[1-9][0-9]*")) {
            return new Request(format, Long.parseLong(rows), 0, rows + "-rows");
        }
        String size = options.getOrDefault("--size", "");
        if (!size.matches("[1-9][0-9]*(MB|GB)")) {
            throw new IllegalArgumentException(USAGE);
        }
        long bytes = Math.multiplyExact(Long.parseLong(size.substring(0, size.length() - 2)),
                size.endsWith("GB") ? 1_000_000_000L : 1_000_000L);
        return new Request(format, 0, bytes, size);
    }

    static long generate(Path output, Request request) throws IOException {
        if (Files.exists(output)) {
            throw new IOException("File already exists: " + output);
        }
        Path temp = Files.createTempFile(output.toAbsolutePath().getParent(), ".orders-", ".tmp");
        try {
            long target = request.bytes();
            long rows = request.rows() > 0 ? request.rows() : 40_000;
            long actual = 0;
            for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
                writeOrders(temp, request.format(), rows);
                // Measure after close to include compression and the footer.
                actual = Files.size(temp);
                if (request.rows() > 0 || Math.abs(actual - target) <= target / 20) {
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

    @FunctionalInterface
    private interface OrderSink {
        void write(GenericRecord order) throws IOException;
    }

    private static void streamOrders(long rows, OrderSink sink) throws IOException {
        Random random = new Random(42);
        for (long i = 0; i < rows; i++) {
            GenericRecord order = new GenericData.Record(ORDER);
            order.put("orderId", i + 1);
            order.put("customerId", 1L + random.nextInt(100_000));
            order.put("productName", PRODUCTS[random.nextInt(PRODUCTS.length)]);
            order.put("quantity", 1 + random.nextInt(10));
            order.put("priceCents", 100 + random.nextInt(200_000));
            order.put("status", STATUSES[random.nextInt(STATUSES.length)]);
            order.put("createdAtMillis", 1_704_067_200_000L + random.nextLong(31_536_000_000L));
            sink.write(order);
        }
    }

    private static void writeOrders(Path file, String format, long rows) throws IOException {
        switch (format) {
            case "parquet" -> writeParquet(file, rows);
            case "avro" -> writeAvro(file, rows);
            case "orc" -> writeOrc(file, rows);
            default -> throw new IllegalArgumentException(USAGE);
        }
    }

    private static void writeParquet(Path file, long rows) throws IOException {
        try (var writer = AvroParquetWriter.<GenericRecord>builder(new LocalOutputFile(file))
                .withSchema(ORDER)
                .withWriteMode(ParquetFileWriter.Mode.OVERWRITE)
                .withCompressionCodec(CompressionCodecName.SNAPPY)
                .withRowGroupSize(8L * 1024 * 1024)
                .build()) {
            streamOrders(rows, writer::write);
        }
    }

    private static void writeAvro(Path file, long rows) throws IOException {
        try (var writer = new DataFileWriter<>(new GenericDatumWriter<GenericRecord>(ORDER))) {
            writer.setCodec(CodecFactory.snappyCodec());
            writer.create(ORDER, file.toFile());
            streamOrders(rows, writer::append);
        }
    }

    private static void writeOrc(Path file, long rows) throws IOException {
        TypeDescription schema = TypeDescription.createStruct();
        for (Schema.Field field : ORDER.getFields()) {
            schema.addField(field.name(), switch (field.schema().getType()) {
                case LONG -> TypeDescription.createLong();
                case INT -> TypeDescription.createInt();
                case STRING -> TypeDescription.createString();
                default -> throw new IllegalArgumentException("Unsupported field " + field.name());
            });
        }
        // Avoid creating Hadoop checksum sidecars for temporary local files.
        Configuration conf = new Configuration(false);
        var path = new org.apache.hadoop.fs.Path(file.toUri());
        try (var fs = new RawLocalFileSystem()) {
            fs.initialize(file.toUri(), conf);
            var options = OrcFile.writerOptions(conf).fileSystem(fs).setSchema(schema)
                    .stripeSize(8L * 1024 * 1024).compress(CompressionKind.SNAPPY).overwrite(true);
            try (var writer = OrcFile.createWriter(path, options)) {
                var batch = schema.createRowBatch();
                streamOrders(rows, order -> {
                    int row = batch.size++;
                    for (int col = 0; col < batch.numCols; col++) {
                        Object value = order.get(col);
                        if (batch.cols[col] instanceof BytesColumnVector strings) {
                            strings.setVal(row, value.toString().getBytes(StandardCharsets.UTF_8));
                        } else {
                            ((LongColumnVector) batch.cols[col]).vector[row] = ((Number) value).longValue();
                        }
                    }
                    if (batch.size == batch.getMaxSize()) {
                        writer.addRowBatch(batch);
                        batch.reset();
                    }
                });
                if (batch.size > 0) {
                    writer.addRowBatch(batch);
                }
            }
        }
    }
}
