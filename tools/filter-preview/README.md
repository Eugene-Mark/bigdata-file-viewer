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

## Session lifecycle

Use JDK 17 and the packaged JAR. The demo replaces the first filter when its
preview arrives, waits for the replacement index, jumps to its last page
when available, clears the result and closes the file.

```sh
java -cp target/BigdataFileViewer-1.5-jar-with-dependencies.jar tools/filter-preview/SessionDemo.java docs/samples/orders-nested.parquet "TRUE" "FALSE"
```

Create one `FilterSession` per open file on the owner thread. Supply a FIFO
dispatcher back to that thread (for JavaFX, `Platform::runLater`) and a
snapshot listener. Call apply, page, cancel and close on that same thread.

- `apply` replaces the filter. PREVIEWING clears old results. INDEXING carries
  the detached preview. READY adds the exact match and page counts.
- `page` takes a one-based page in range. PAGING retains the displayed page.
  Later jumps supersede pending reads and reuse the index.
- `cancel` clears the whole filter. CANCELLED and FAILED allow a fresh apply.
  Requests signal JDBC cancellation and check for cancellation during reads.
  Opening a file and binding a statement may still need to finish.
- `close` is terminal and nonblocking. Observe `closed()` for actual cleanup.
  Keep the file unchanged until cleanup finishes. A queued callback from a
  superseded request cannot update the session.

## Desktop filter smoke test

Run on a desktop with JDK 17. An optional file path opens the file at startup.

```sh
java -jar target/BigdataFileViewer-1.5-jar-with-dependencies.jar docs/samples/orders-nested.parquet
```

1. Open a local Parquet file. Enter `TRUE` and press
   Return. Check that the final match count equals the file row count.
2. Enter `FALSE` and click Apply. Expect no rows and disabled navigation.
3. Try `1 >`. Check the inline error. Clear should restore the first unfiltered
   page and the original page size. Escape in the input also clears the filter.
4. On a large file, change conditions while indexing, cancel a running
   filter, and close the file while indexing. Check for stale updates.
5. With at least 201 matches, jump to page 3. Row numbers show match ranks.
   Filtered pages use 100 rows. Page size stays locked until the filter is
   cleared. Export becomes available when the exact count and page are ready.
   Verify both light and dark themes.
6. Open an ORC or Avro file. The filter bar should disappear.

## Export filtered results

With a local Parquet file open, apply a condition and wait for the exact
match count. Choose **File → Export…**. Select **All matches** or **Current
page**. All matches streams the applied filter in file order on a separate
DuckDB connection. Current page uses the displayed result. Editing the input
without applying it does not change either export. Use **Select Columns**
before exporting to enable the selected-column option.

For an orders file with consecutive orderId values starting at 1, apply
`orderId <= 205` and jump to page 3. Export CSV, JSON, JSON Lines and Excel.
Expect 205 records for all matches and IDs 201 through 205 for current page.
For CSV and Excel, exclude the header when counting records. For zero results,
JSON is an empty array, JSON Lines is empty and Excel has a header only.

CSV uses unquoted NULL for missing values and quotes literal "NULL" with
the default comma separator. Some CSV readers discard this distinction.
Use JSON or JSON Lines to preserve nulls, nested objects and arrays.
Excel stores nested values as JSON text and high-precision numbers as text.
Filtered timestamps and binary values follow the preview representation.

To test cancellation, export a large result to a disposable destination
and cancel during the scan. Existing output should remain intact and no
temporary export should remain. Clear the filter to export the original file.

## Filter editor

The editor highlights the predicate locally. Typing does not run a query.
Start typing a top-level column name to see up to
eight case-insensitive prefix matches in file order. Use Up/Down and Tab,
or click a suggestion. Ordinary names are inserted as typed in the schema.
Reserved words and special names are double-quoted, with embedded quotes
escaped. Starting a prefix with a double quote preserves explicit quoting. Suggestions use the open file's full schema,
including hidden columns.

Enter applies the filter. Shift+Enter inserts a line break. Escape dismisses
the suggestions first, then clears the filter. Deleting the condition or
leaving only whitespace cancels any active filter and returns to the first
unfiltered page automatically. Switch files to check that the
new suggestions and undo history only belong to the new file.

For the orders sample, type `pri` then Tab and complete this predicate.
Check both light and dark themes and confirm that typing inside a quoted
string does not suggest columns.

```sql
priceCents > 100000 AND status = 'PAID'
```

## Column statistics

Open a local Parquet file and choose **View → Column Statistics** or click
**Statistics** on the toolbar. Select a column using the dropdown, a grid
header or a cell. Schema Explorer, Parquet Inspector and Column Statistics share a single
right panel. Schema Explorer opens by default. Click the active toolbar
button again to return to the full-width grid.

1. With the orders sample, choose `orderId` and apply `orderId <= 205`.
   Expect 205 non-null values, minimum 1, maximum 205, mean 103 and sum 21,115.
2. Jump to page 3 and edit the predicate without applying it. The statistics
   should still cover all 205 rows. Apply `FALSE` to check the empty state.
3. Clear the filter to restore full-file statistics. Switch columns rapidly,
   then switch to Inspector or close the file while a query is running.

Distinct counts for supported non-boolean columns above 100,000 rows use
DuckDB's approximate count and are marked **Distinct (est.)**. Hover over
the mean for the full value. Nested columns show counts only.

### Distributions

Open Statistics on the order sample. Basic counts appear before the cancellable
distribution query. The chart covers all matching non-null rows, across pages.

- Select `status`, then apply `quantity > 9 AND priceCents > 1000`. Verify
  4,839,594 rows and PENDING at 1,210,948 (25.02%). Clear the filter.
- Select `quantity` for ten discrete bars. Hover for counts and percentages.
  Select `priceCents` for 20 bins, population standard deviation and percentiles.
  Percentiles use approximate aggregation above 100,000 non-null rows.
- Select `createdAtMillis` and enable **View as Unix milliseconds (UTC)**.
  Expect monthly bars for January through December 2024. Uncheck to restore
  numeric charts. Native dates and timestamps use calendar buckets directly.
- Switch columns during loading, then cancel and retry the distribution query.
  The overview should stay visible. Top values are limited to ten with the
  remainder grouped as Others. A distinct count or estimate above 100,000
  defers grouping until you click **Calculate top values**. Cancel and retry
  without losing the overview, histogram or percentiles. A complete top list replaces the distinct estimate.

### Chart interactions

- Select `priceCents`. Check the **Rows** axis and hover over a bar for its
  range, count and percentage. Resize the dock to check tick spacing.
- Hover or focus P25 through P99. The highlighted value should follow the
  selected label. Compare **Show all values** with the plotted positions.
  The band spans P25–P75, the vertical line marks the median and the diamond
  marks the mean. The axis spans the observed minimum and maximum.
- Select `status`. Switch **Bars** to **Pie** and check the legend. Apply
  a filter and verify that Pie stays selected. Select `orderId` filtered
  to `orderId <= 205` for ten values plus Others, then `orderId = 1` for
  a single slice and coincident percentiles.

### Interactive filtering

Open a local Parquet file. Each shortcut appends a condition to the text in
the Filter editor with AND, groups the existing expression and applies it.
Clear the editor between independent checks.

- Right-click a scalar cell and choose **Filter by This Value** or **Exclude
  This Value**. On the order sample, include SHIPPED and then exclude Laptop.
  Confirm the filter shows 9,721,543 rows. Repeat after moving the columns.
- Excluding a non-null value retains null rows. Filtering an actual null uses
  IS NULL, while the string 'NULL' remains a string. Non-null nested and
  binary cells retain their copy and inspection actions.
- Click a Top values bar, pie slice or legend entry. Check the matching row
  count against the original frequency, including Others. Others excludes
  the listed values and nulls.
- Click a non-empty histogram bin or time interval. Verify the matching count
  and that the neighboring interval does not include the same boundary.
  On createdAtMillis, enable Unix milliseconds and select January 2024.
  The filter should use the UTC millisecond bounds of January and February.
- Clear the editor to restore the first page and full-file charts. Check
  that the right-click copy actions still work for other file formats.
