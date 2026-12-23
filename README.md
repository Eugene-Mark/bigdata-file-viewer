# Bigdata File Viewer

[![GitHub stars](https://img.shields.io/github/stars/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer)
[![GitHub release](https://img.shields.io/github/v/release/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![Total downloads](https://img.shields.io/github/downloads/Eugene-Mark/bigdata-file-viewer/total)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![GitHub license](https://img.shields.io/github/license/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/blob/master/LICENSE)

Open **Parquet, ORC and Avro** files on Windows, macOS and Linux. Inspect nested fields, compare value distributions and export rows to CSV.

**[Website](https://eugene-mark.github.io/bigdata-file-viewer/) · [Download][1] · [Interactive Demo](https://eugene-mark.github.io/bigdata-file-viewer/#explore) · [Screenshots](https://eugene-mark.github.io/bigdata-file-viewer/#screens) · [Report an Issue](https://github.com/Eugene-Mark/bigdata-file-viewer/issues)**

Try the demo with built-in samples, or install the desktop app to open your own files.

[![Desktop viewer showing an Avro schema alongside two records](docs/main-page.png)](https://eugene-mark.github.io/bigdata-file-viewer/#screens)

## Features

- Browse records page by page and choose which columns to display.
- Inspect schemas and complex types, including arrays, maps and structs.
- Run aggregations and [view the distribution of values in a column](docs/proportion-page.png).
- Export data to CSV.

## Installation

[Download v1.4 from GitHub Releases][1]. The macOS and Windows installers include Java 17 and JavaFX. No separate Java installation is required. All three installers are unsigned.

| Platform | Package |
| --- | --- |
| macOS (Apple Silicon) | `BigdataFileViewer-1.4-macos-aarch64.dmg` |
| macOS (Intel) | `BigdataFileViewer-1.4-macos-x86_64.dmg` |
| Windows (x64) | `BigdataFileViewer-1.4-windows-x64.msi` |
| Linux | [Build from source](#build) |

## Usage

1. Choose **File → Open** and select a Parquet, ORC or Avro file. For files without an extension, the viewer tries Parquet.
2. Expand **Schema Information** to inspect field names and types.
3. Under **View**, choose **Add/Remove Properties** to select columns. To change the page size, enter the maximum row count and select **Go**.
4. Choose **File → Save as → CSV** to export the data.

[Watch the desktop walkthrough (GIF)][2]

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

Opening a file still loads all display rows into memory. The page size only controls how many rows are shown at once.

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
