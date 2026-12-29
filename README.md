# Bigdata File Viewer

[![GitHub stars](https://img.shields.io/github/stars/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer)
[![GitHub release](https://img.shields.io/github/v/release/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![Total downloads](https://img.shields.io/github/downloads/Eugene-Mark/bigdata-file-viewer/total)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![GitHub license](https://img.shields.io/github/license/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/blob/master/LICENSE)

Open **Parquet, ORC and Avro** files on macOS, Windows and Linux. Browse records locally, inspect nested values and export the rows you need.

**[Download v1.5][1] · [Website][site] · [User guide][guide] · [Interactive demo][demo] · [Report an issue](https://github.com/Eugene-Mark/bigdata-file-viewer/issues)**

**Lazy loading for local Parquet** lets you browse files larger than the Java heap. In the [lazy loading test][browse], we opened a 2.05 GB file with 100 million orders and jumped to page 100,000 with a 1 GiB heap limit.

[![Nested orders in the desktop app with Schema Explorer, the data grid and Parquet Inspector](docs/images/layout.png)][guide]

## Features

| Task | What you can do in v1.5 |
| --- | --- |
| [Open a file][guide] | Drop a local file onto the window or open a file from HDFS or Amazon S3. [Source builds][advanced] also support custom S3 endpoints and path-style access. |
| [Browse large Parquet files][browse] | Jump between pages without loading every row. Adjust the page size and select or reorder columns. |
| [Copy data][copy] | Copy a cell, range or row. Include headers when pasting into a spreadsheet. |
| [Explore a schema][schema] | Search the field tree or select part of the formatted JSON schema. |
| [Inspect a cell][cell] | Double-click a value to explore arrays, structs and maps. Copy a path or switch between hex and Base64 for local Parquet bytes. |
| [Inspect a Parquet file][layout] | Explore row groups, column chunks, footer fields and custom metadata. |
| [Export rows][export] | Save CSV, JSON, JSON Lines or Excel. Choose rows and columns independently. |
| [Customize the workspace][keys] | Switch light and dark themes, toggle panels and use keyboard shortcuts. |
| [Analyze a column][advanced] | Launch with `-a` for experimental aggregations and value distributions. |

**Format support** — On-demand paging and JSON, JSON Lines and Excel export require a local Parquet file in viewer mode. Remote sources, ORC, Avro and analytics mode can load the full dataset and support CSV export.

## Installation

[Download v1.5 from GitHub Releases][1]. The macOS and Windows installers include Java 17 and JavaFX. No separate Java installation is required. All three installers are unsigned.

| Platform | Package |
| --- | --- |
| macOS (Apple Silicon) | [BigdataFileViewer-1.5-macos-aarch64.dmg](https://github.com/Eugene-Mark/bigdata-file-viewer/releases/download/v1.5/BigdataFileViewer-1.5-macos-aarch64.dmg) |
| macOS (Intel) | [BigdataFileViewer-1.5-macos-x86_64.dmg](https://github.com/Eugene-Mark/bigdata-file-viewer/releases/download/v1.5/BigdataFileViewer-1.5-macos-x86_64.dmg) |
| Windows (x64) | [BigdataFileViewer-1.5-windows-x64.msi](https://github.com/Eugene-Mark/bigdata-file-viewer/releases/download/v1.5/BigdataFileViewer-1.5-windows-x64.msi) |
| Linux | [Build from source](#build) |

## Usage

Try the [nested orders sample](https://eugene-mark.github.io/bigdata-file-viewer/samples/orders-nested.parquet) in v1.5.

1. Drop the downloaded file onto the viewer. Look for 24 rows and seven columns.
2. Double-click the first cell in **items**. Switch to **JSON** in **Cell Inspector** to see the full list of products.
3. Press Esc. Choose **File → Export…** and select Excel to save the orders as a workbook.

[Read the full user guide][guide] · [Export options and type mappings][export] · [Troubleshooting][help]

## Build

Install **JDK 17** and Maven. Maven resolves the JavaFX dependencies for your platform. Run these commands from the repository root to check the JDK, run the tests, build the application and launch it.

```sh
mvn -v
mvn clean verify
java -jar target/BigdataFileViewer-1.5-jar-with-dependencies.jar
```

**Upgrading from Java 8 or 11?** New builds and standalone JARs require Java 17 or later. Set `JAVA_HOME` to your JDK 17 directory and update `PATH` so `java -version` and `mvn -v` both report Java 17. Remove `-Pjava11` and `-Pjava17` from existing build commands.

To test Excel sheet rollover separately, run `mvn -Dtest=ExcelRolloverIT -DargLine=-Xmx1g test`.

### Test a local MinIO connection

With a disposable MinIO server on your machine, set `MINIO_ROOT_USER` and `MINIO_ROOT_PASSWORD` in the test shell to match that instance. Run the following command from the repository root, replacing 9000 with the S3 API port if needed.

```sh
mvn -Dtest=MinioIT -Dminio.port=9000 test
```

The test connects only to loopback. It creates a unique bucket, uploads the nested orders sample, checks path-style reads and authentication errors, then removes its object and bucket. The default build does not require MinIO.

## Parquet compatibility

The Parquet viewer reads the native Parquet schema and preserves column names such as `order-id` and `First Name`. The grid and CSV export interpret legacy [INT96][9] values as Julian day numbers and nanoseconds since midnight. Timestamps use the proleptic Gregorian calendar with up to nine fractional digits and no time zone conversion. Values outside years 0001–9999 or with invalid times of day appear as hexadecimal bytes, as do raw binary values.

## Planned for v1.6

Row filtering is the main focus of v1.6. In v1.5, you can search schema fields and inspect individual cells. Searching across rows is not available yet.

## Contributing

[Report a bug or suggest a feature](https://github.com/Eugene-Mark/bigdata-file-viewer/issues). For file-reading issues, include your operating system, viewer version, file format and a minimal example without sensitive data.

## License

[GNU General Public License v2](LICENSE)

## Acknowledgements

Thanks to [Meindert Deen][5], [sedzisz][6], [barabulkit][7] and [marcomalva][8] for their contributions.

[1]: https://github.com/Eugene-Mark/bigdata-file-viewer/releases/tag/v1.5
[site]: https://eugene-mark.github.io/bigdata-file-viewer/
[demo]: https://eugene-mark.github.io/bigdata-file-viewer/#explore
[guide]: https://eugene-mark.github.io/bigdata-file-viewer/guide/
[browse]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#browse
[copy]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#copy
[schema]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#schema
[cell]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#cell
[layout]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#layout
[export]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#export
[keys]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#keys
[advanced]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#advanced
[help]: https://eugene-mark.github.io/bigdata-file-viewer/guide/#help
[5]: https://github.com/mdeenah
[6]: https://github.com/sedzisz
[7]: https://github.com/barabulkit
[8]: https://github.com/marcomalva
[9]: https://issues.apache.org/jira/browse/PARQUET-1480
