# Order dataset generator

Generate one local Parquet, Avro or ORC file for Bigdata File Viewer benchmarks.
All three formats use Snappy compression. The tool needs Java 17 and Maven.
Run the following commands from `tools/data-generator` and keep the packaged
JAR next to its `lib/` directory.

```sh
mvn clean verify
java -jar target/data-generator.jar --template order --format parquet --size 10MB
```

Open `order-10MB.parquet` via **File > Open** in the viewer. The tool reports
the final byte count and number of rows. Move existing files before rerunning
the same command to avoid a filename conflict.

## Choose one target

Use `--rows` to compare readers on the same orders. The count must be a positive
whole number. Each command writes exactly that many rows in one pass.

```sh
for format in parquet avro orc; do
  java -jar target/data-generator.jar --template order --format "$format" --rows 1000000
done
```

This creates `order-1000000-rows.parquet`, `order-1000000-rows.avro` and
`order-1000000-rows.orc`. Their physical sizes can differ.

Use `--size` to compare the experience of opening similarly sized files.
Specify a positive whole number followed by `MB` or `GB` (decimal units).
For example, `10MB` accepts 9,500,000 through 10,500,000 bytes.
Different formats can fit different row counts within the same target.

The tool streams 40,000 sample orders to a temporary file, measures the
closed file including its footer, then adjusts the row count proportionally.
It makes at most four writes including the sample. If the size still misses
the tolerance it exits with an error and removes the temporary file.

## Repeatability

Each write restarts the same sequence with seed 42. Orders have sequential
`orderId` values starting at 1, `customerId`, `productName`, `quantity`,
unit price in `priceCents`, `status` and Unix time in `createdAtMillis`.
Compare logical records across runs with the same build. File metadata such
as Avro sync markers can vary even when all records match.
