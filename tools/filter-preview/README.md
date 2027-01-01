# Local Parquet filter preview

Run from the project root with JDK 17. The source launcher exercises the shaded
JAR, including the native DuckDB JDBC driver, without starting JavaFX.

```sh
mvn -Dtest=DuckDbFilterEngineTest package
java -cp target/BigdataFileViewer-1.5-jar-with-dependencies.jar tools/filter-preview/FilterPreview.java docs/samples/orders-nested.parquet "TRUE"
```

Replace the path and condition to test another local file. Supply a predicate
without WHERE, for example `(tip_amount * 100) / fare_amount > 60`. Quote
identifiers with double quotes and string values with single quotes.
Comparisons, arithmetic, BETWEEN, IN, LIKE, boolean operations, NULL checks,
NULLIF and nested field access are supported. Statements, subqueries and
arbitrary function calls are rejected. DuckDB parses the expression and the
engine checks the parsed tree before execution. Re-run the expression tests
when changing the driver version.

The preview returns up to 100 matches in file order. Its size is not a total
count. Division by zero yields NULL. The API preserves SQL NULL as Java null,
formats nested values as JSON and binary as hex, and displays zoned timestamps
in UTC. DuckDB 1.4.3 reads INT96 with microsecond precision.

Use one engine per open file, serially on a worker thread, and close it with
try-with-resources. Each connection uses two threads, a 256 MB DuckDB memory
limit and no temporary spill directory. The limit does not bound process RSS
or the size of individual Java strings. The engine restricts external reads to
the selected file. Only open trusted local files.

## Indexed pages

Append one or more **one-based** page numbers to build a single index and
read those pages in the requested order. Omit page numbers for preview only.

```sh
java -cp target/BigdataFileViewer-1.5-jar-with-dependencies.jar tools/filter-preview/FilterPreview.java docs/samples/orders-nested.parquet "TRUE" 1 2 1
```

Call `engine.index(condition)` once on a worker thread. The returned result
exposes `count()`, `pageCount()` and `page(number)`. Pages contain at most 100
rows. A page past the end is empty, including page 1 for zero matches.
Keep the engine open and the underlying file unchanged. Release old results
when changing filters so their Java heap storage can be reclaimed.

Each occupied block of 65,536 file rows uses 8 KiB of bitmap plus metadata.
A cumulative count per block maps ranks to file positions. Page reads use
an inclusive range, an exact list of positions and explicit ordering.
A physical column named file_row_number (case insensitive) triggers numbering
before filtering with row_number() over (), which may scan more data per page.
