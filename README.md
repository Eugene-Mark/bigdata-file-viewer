# Bigdata File Viewer

[![GitHub stars](https://img.shields.io/github/stars/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer)
[![GitHub release](https://img.shields.io/github/v/release/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![Total downloads](https://img.shields.io/github/downloads/Eugene-Mark/bigdata-file-viewer/total)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![GitHub license](https://img.shields.io/github/license/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/blob/master/LICENSE)

Open **Parquet, ORC and Avro** files on macOS, Windows and Linux. Browse large local Parquet files one page at a time, inspect nested records and export the rows you need.

**[Download v1.5][1] · [Website][site] · [Try the v1.6 demo][dataset-demo] · [User guide][guide] · [Report an issue](https://github.com/Eugene-Mark/bigdata-file-viewer/issues)**

## What's new in v1.6

**Available in the [source build](#build).** The packaged release is still v1.5. You can [try the new workflow in your browser][dataset-demo] without installing anything.

| What you want to do | How to do it |
| --- | --- |
| Browse a folder | Choose **Open Folder** to search a directory tree and switch between individual Parquet, ORC and Avro files. |
| Query multiple Parquet files | Right-click a folder and choose **Open as Dataset**. Browse matching files as one table, including Hive partition columns such as `year` and `month`. Enable **Source File** in **Select Columns** to trace a row back to its file. |
| Filter and sort | Enter a SQL condition with column completion and syntax highlighting, or right-click a cell to include or exclude its value. Click a column header to sort all matching rows, including those on other pages. |
| Analyze a column | Open **Statistics** for null counts, distinct counts, top values, histograms, percentiles and time distributions. Click a bar or pie slice to narrow the results. Statistics follow the applied filter. |
| Save the result | Export all matches or the current page in sort order. Choose columns and save as CSV, JSON, JSON Lines, Excel or Parquet. Parquet supports Snappy, Zstandard, GZIP and uncompressed output. |

### Try it with six Parquet files

1. [Download the sample dataset][orders] and unzip it. Open the **orders** folder in the [source build](#build).
2. Right-click **orders** in the file tree and choose **Open as Dataset**. The six files contain 4,500 orders across three months.
3. Paste this condition into **Filter** and click **Apply**. Enter only the condition, without `WHERE`.

```sql
month = '02' AND quantity >= 5
```

You should see **900 orders**. Click **orderId** twice to sort descending. The first order is **3000**. Open **Statistics** for **quantity** to see the distribution across all 900 matches.

**Dataset requirements.** Use a local Parquet folder with the same columns, types, column order and partition layout across files. Partition values are strings, so `'02'` keeps its leading zero. A partition name that duplicates a file column prevents the dataset from opening. If you choose to skip unreadable files, the viewer marks the dataset as incomplete.

## More ways to explore your data

| Task | What you can do |
| --- | --- |
| [Browse large Parquet files][browse] | Jump to any page without loading the whole file. In our test, we opened a 2.05 GB file with 100 million rows and jumped to page 100,000 with a 1 GiB Java heap limit. |
| [Explore a schema][schema] | Search fields, inspect formatted JSON or generate DuckDB `CREATE TABLE` SQL for local Parquet. |
| [Inspect Parquet metadata][layout] | Explore row groups, column chunks and footer metadata. For a dataset, switch from the overview to a specific file. |
| [Inspect a cell][cell] | Explore nested arrays, structs and maps. For local Parquet binary values, preview images, inspect hex, Base64 or UTF-8 and save the original bytes. |
| Format columns | Display timestamps in a different time zone, switch to scientific notation, wrap text or reveal invisible characters. |
| [Copy data][copy] | Copy a cell, range or row. Include headers when pasting into a spreadsheet. |
| [Open remote files][advanced] | Read from HDFS or Amazon S3. Source builds also support custom S3 endpoints and path-style access. |

**Format support.** DuckDB filtering, global sorting, column statistics and multi-file queries apply to local Parquet. ORC, Avro and remote sources can load the full file into memory. CSV export is available across formats.

## Installation

[Download v1.5 from GitHub Releases][1]. The macOS and Windows installers include Java 17 and JavaFX. No separate Java installation is required. All three installers are unsigned.

| Platform | Package |
| --- | --- |
| macOS (Apple Silicon) | [BigdataFileViewer-1.5-macos-aarch64.dmg](https://github.com/Eugene-Mark/bigdata-file-viewer/releases/download/v1.5/BigdataFileViewer-1.5-macos-aarch64.dmg) |
| macOS (Intel) | [BigdataFileViewer-1.5-macos-x86_64.dmg](https://github.com/Eugene-Mark/bigdata-file-viewer/releases/download/v1.5/BigdataFileViewer-1.5-macos-x86_64.dmg) |
| Windows (x64) | [BigdataFileViewer-1.5-windows-x64.msi](https://github.com/Eugene-Mark/bigdata-file-viewer/releases/download/v1.5/BigdataFileViewer-1.5-windows-x64.msi) |
| Linux | [Build from source](#build) |

## Try the stable release

Open the [nested orders sample](https://eugene-mark.github.io/bigdata-file-viewer/samples/orders-nested.parquet) in v1.5.

1. Drop the downloaded file onto the viewer. Look for 24 rows and seven columns.
2. Double-click the first cell in **items**. Switch to **JSON** in **Cell Inspector** to see the full list of products.
3. Press Esc. Choose **File → Export…** and select Excel to save the orders as a workbook.

[![The v1.5 desktop viewer with nested orders, Schema Explorer and Parquet Inspector](docs/images/layout.png)][guide]

[Read the full user guide][guide] · [Export options and type mappings][export] · [Troubleshooting][help]

## Build

To try the v1.6 features, use the latest `master` branch. Install **JDK 17** and Maven. Maven resolves the JavaFX dependencies for your platform. Run these commands from the repository root to check the JDK, run the tests, build the application and launch it.

```sh
mvn -v
mvn clean verify
java -jar target/BigdataFileViewer-1.5-jar-with-dependencies.jar
```

The preview build still uses `1.5` in the JAR filename.

**Upgrading from Java 8 or 11?** New builds and standalone JARs require Java 17 or later. Set `JAVA_HOME` to your JDK 17 directory and update `PATH` so `java -version` and `mvn -v` both report Java 17. Remove `-Pjava11` and `-Pjava17` from existing build commands.

To test Excel sheet rollover separately, run `mvn -Dtest=ExcelRolloverIT -DargLine=-Xmx1g test`.

## Parquet compatibility

The grid preserves field names such as `order-id` and `First Name`. In a filter, use double quotes for these identifiers and single quotes for text values, for example `"First Name" = 'Sam'`.

Direct browsing reads legacy [INT96][9] timestamps with up to nine fractional digits. DuckDB can reduce INT96 and UTC-adjusted nanosecond timestamps to microsecond precision when filtering, sorting, computing statistics or exporting Parquet. Keep the original files if nanosecond precision matters.

## Contributing

[Report a bug or suggest a feature](https://github.com/Eugene-Mark/bigdata-file-viewer/issues). For file-reading issues, include your operating system, viewer version, file format and a minimal example without sensitive data.

## License

[GNU General Public License v2](LICENSE)

## Acknowledgements

Thanks to [Meindert Deen][5], [sedzisz][6], [barabulkit][7] and [marcomalva][8] for their contributions.

[1]: https://github.com/Eugene-Mark/bigdata-file-viewer/releases/tag/v1.5
[site]: https://eugene-mark.github.io/bigdata-file-viewer/
[dataset-demo]: https://eugene-mark.github.io/bigdata-file-viewer/#dataset
[orders]: https://eugene-mark.github.io/bigdata-file-viewer/samples/orders-partitioned.zip
[guide]: https://eugene-mark.github.io/bigdata-file-viewer/guide/
[browse]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#browse
[copy]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#copy
[schema]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#schema
[cell]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#cell
[layout]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#layout
[export]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#export
[advanced]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#advanced
[help]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#help
[5]: https://github.com/mdeenah
[6]: https://github.com/sedzisz
[7]: https://github.com/barabulkit
[8]: https://github.com/marcomalva
[9]: https://issues.apache.org/jira/browse/PARQUET-1480
