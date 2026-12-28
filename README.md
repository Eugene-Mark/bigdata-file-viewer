# Bigdata File Viewer

[![GitHub stars](https://img.shields.io/github/stars/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer)
[![GitHub release](https://img.shields.io/github/v/release/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![Total downloads](https://img.shields.io/github/downloads/Eugene-Mark/bigdata-file-viewer/total)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![GitHub license](https://img.shields.io/github/license/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/blob/master/LICENSE)

Open **Parquet, ORC and Avro** files on Windows, macOS and Linux. Inspect nested fields, compare value distributions and export rows to CSV, JSON, JSON Lines or Excel.

**[Website](https://eugene-mark.github.io/bigdata-file-viewer/) · [Download][1] · [Interactive Demo](https://eugene-mark.github.io/bigdata-file-viewer/#explore) · [Screenshots](https://eugene-mark.github.io/bigdata-file-viewer/#screens) · [Report an Issue](https://github.com/Eugene-Mark/bigdata-file-viewer/issues)**

Try the demo with built-in samples, or install the desktop app to open your own files.

[![Desktop viewer showing an Avro schema alongside two records](docs/main-page.png)](https://eugene-mark.github.io/bigdata-file-viewer/#screens)

## Features

- Browse records page by page and choose which columns to display.
- Inspect schemas and complex types, including arrays, maps and structs.
- Run aggregations and [view the distribution of values in a column](docs/proportion-page.png).
- Export data to CSV, or export local Parquet files to JSON, JSON Lines or Excel in viewer mode.

## Installation

[Download v1.4 from GitHub Releases][1]. The macOS and Windows installers include Java 17 and JavaFX. No separate Java installation is required. All three installers are unsigned.

| Platform | Package |
| --- | --- |
| macOS (Apple Silicon) | `BigdataFileViewer-1.4-macos-aarch64.dmg` |
| macOS (Intel) | `BigdataFileViewer-1.4-macos-x86_64.dmg` |
| Windows (x64) | `BigdataFileViewer-1.4-windows-x64.msi` |
| Linux | [Build from source](#build) |

## Usage

1. Drop a Parquet, ORC or Avro file onto the window or choose **File → Open File…** (Ctrl+O or ⌘O) for local files or **File → Open Remote** for HDFS and Amazon S3. Files without an extension are treated as Parquet.
2. Use **View** or the toolbar to toggle **Schema Explorer** and **Parquet Inspector**. The inspector is available for Parquet files. **Analytics** appears when launched with `-a`. Switch between light and dark under **View → Theme**.
3. Choose **Select Columns** (Ctrl+Shift+C or ⌘⇧C). Search by name to select or deselect just the matches. **Apply** updates the grid. Opening another file restores all columns. To copy, select a cell, Shift-click to extend a range, or click a row number. Press Ctrl+C (⌘C on macOS) or right-click for **Copy with Headers**.
4. Change **Rows per page** below the grid or choose **View → Rows per Page…** for a custom size. The new page includes the first row of the previous page.
5. Choose **File → Export…** (Ctrl+E or ⌘E) or click **Export** on the toolbar. **Close File** (Ctrl+W or ⌘W) leaves the viewer open.

Double-click a data cell to open **Cell Inspector**. Search nested fields and values in **Tree**, copy a path such as `items[1].options.color`, or switch to **JSON** to select formatted text. Press Esc to return to the grid.

[Watch the desktop walkthrough (GIF)][2]

### Export

Choose **All rows** or **Current page**, then **All columns** or **Selected columns**. Selected columns follow the grid order. This option appears only when the selection or order differs from the file. The current page uses the rows on screen when the dialog opens. Export preserves source row order and writes incrementally. Text formats use UTF-8.

- **CSV** supports a custom delimiter and an optional header. The viewer remembers the delimiter after a successful CSV export.
- **JSON** writes an array of records with optional pretty printing. An empty file produces `[]`.
- **JSON Lines** writes one compact record per line. An empty file produces zero lines.
- **Excel** writes an `.xlsx` workbook. The dialog shows how many sheets the selected rows will need.

JSON and Excel formats require a local Parquet file in normal viewer mode. Analytics mode (`-a`), remote sources, Avro and ORC retain CSV export. Allow space for the full export. The viewer writes a temporary file beside the destination and replaces the destination only after a successful write. Cancellation or failure discards the temporary file.

#### Excel export

Each worksheet holds up to 1,048,575 data rows plus a frozen header with filters. The viewer starts another sheet automatically. For very large exports, consider CSV or JSON Lines.

- Integers and decimals with more than 15 digits of precision are stored as text. Formula-like strings stay literal. Nested values use JSON text, timestamps use the same strings as JSON, and nulls leave blank cells.
- Excel allows 16,384 columns and 32,767 characters per cell. If a limit is exceeded, the viewer reports an error and leaves the destination unchanged.
- Apache POI SXSSF keeps a window of 100 rows. It writes compressed sheet data in the JVM temporary directory and stages the workbook beside the destination. Both need free disk space at the same time. With a 1 GiB heap, a test export of 1,048,600 seven-column Order records used about 45 MiB for temporary sheet data and 44 MiB for the workbook. Actual sizes depend on the data.

Run the full sheet rollover test separately with `mvn -Dtest=ExcelRolloverIT -DargLine=-Xmx1g test`.

#### Parquet values in JSON

| Parquet value | JSON representation |
| --- | --- |
| Integers, finite floats and decimals | Numbers. Decimal scale is applied without converting to floating point. Consumers using JavaScript numbers may lose precision for large values. |
| Boolean, null, UTF-8 text | Boolean, null, string |
| Struct, list, repeated field | Object or array, including nested nulls |
| Map with text keys | Object |
| Map with other keys | Array of entry records, e.g. `[{"key":3,"value":"three"}]` |
| TIMESTAMP | ISO 8601 string with `Z` for UTC-adjusted values and no zone for local values |
| Legacy INT96 | Zone-free string such as `1970-01-01 12:34:56.123456789`, or hexadecimal for invalid values |
| Raw binary or fixed-length bytes | Lowercase hexadecimal string |
| Non-finite floats | `"NaN"`, `"Infinity"` or `"-Infinity"` |

### Storage

Open files from your local file system, HDFS or Amazon S3. You can also download a file through your cloud provider’s console and open it locally. The storage integrations demonstrate how to read remote files with Java SDKs.

## Build

Install **JDK 17** and Maven. Maven resolves the JavaFX dependencies for your platform. Run these commands from the repository root to check the JDK, run the tests, build the application and launch it.

```sh
mvn -v
mvn clean verify
java -jar target/BigdataFileViewer-1.3-SNAPSHOT-jar-with-dependencies.jar
```

**Upgrading from Java 8 or 11?** New builds and standalone JARs require Java 17 or later. Set `JAVA_HOME` to your JDK 17 directory and update `PATH` so `java -version` and `mvn -v` both report Java 17. Remove `-Pjava11` and `-Pjava17` from existing build commands.

## Known limitations

The Parquet viewer reads the native Parquet schema and preserves column names such as `order-id` and `First Name`. The grid and CSV export interpret legacy [INT96][9] values as Julian day numbers and nanoseconds since midnight. Timestamps use the proleptic Gregorian calendar with up to nine fractional digits and no time zone conversion. Values outside years 0001–9999 or with invalid times of day appear as hexadecimal bytes, as do raw binary values.

Local Parquet files use on-demand paging in viewer mode. ORC, Avro, remote reads and analytics mode can still load the full dataset into memory.

## Contributing

[Report a bug or suggest a feature](https://github.com/Eugene-Mark/bigdata-file-viewer/issues). For file-reading issues, include your operating system, viewer version, file format and a minimal example without sensitive data.

## License

[GNU General Public License v2](LICENSE)

## Acknowledgements

Thanks to [Meindert Deen][5], [sedzisz][6], [barabulkit][7] and [marcomalva][8] for their contributions.

[1]: https://github.com/Eugene-Mark/bigdata-file-viewer/releases
[2]: https://github.com/Eugene-Mark/bigdata-file-viewer/blob/master/resources/demo.gif
[5]: https://github.com/mdeenah
[6]: https://github.com/sedzisz
[7]: https://github.com/barabulkit
[8]: https://github.com/marcomalva
[9]: https://issues.apache.org/jira/browse/PARQUET-1480
