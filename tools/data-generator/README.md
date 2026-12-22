# Order dataset generator

Generate a single local Snappy Parquet file for Bigdata File Viewer benchmarks.
This standalone tool uses Java 17 and Maven. Run these commands from
`tools/data-generator` and keep the JAR next to its `lib/` directory.

```sh
mvn clean verify
java -jar target/data-generator.jar --template order --format parquet --size 10MB
```

The command creates `order-10MB.parquet` in the working directory and prints the
actual bytes and row count. Open the file via **File > Open** in the viewer.
Move the file before rerunning the same command. Existing files are preserved.

## Size and repeatability

Use a positive whole number followed by `MB` or `GB` (decimal units).
For example, `10MB` accepts 9,500,000 through 10,500,000 bytes.
The tool streams 40,000 sample orders to a temporary file, measures the
closed file including its footer, then adjusts the row count proportionally.
It makes at most four writes including the sample. If the size still misses
the tolerance it exits with an error and removes the temporary file.

Each write restarts the same sequence with seed 42. Orders have sequential
`orderId` values starting at 1, `customerId`, `productName`, `quantity`,
unit price in `priceCents`, `status` and Unix time in `createdAtMillis`.
Compare logical records across runs with the same build. Changes to encoding
or compression can affect the row count that fits the requested size.
