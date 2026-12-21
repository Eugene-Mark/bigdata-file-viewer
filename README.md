# bigdata-file-viewer
A cross-platform (Windows, MAC, Linux) desktop application to view Parquet and other common bigdata binary format like ORC, Avro, etc.
Support local file system, HDFS, AWS S3, etc. Add basic data analysis functions like aggregate operations and checking data proportions.

Note, to view **local** bigdata binary files, use a published installer or build from source (see `Usage`). Quite honestly, you can download data files from web portal of AWS, Azure ,etc. before viewing it with this tool. The reason why I integrated the cloud storage system's SDK into this tool is more like a demo of **how to use Java to read files from specific storage system**.

[![GitHub stars](https://img.shields.io/github/stars/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer)
[![GitHub release](https://img.shields.io/github/v/release/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/releases)
[![GitHub license](https://img.shields.io/github/license/Eugene-Mark/bigdata-file-viewer.svg)](https://github.com/Eugene-Mark/bigdata-file-viewer/blob/master/LICENSE)

## Feature List
 - Open and view Parquet, and also ORC and Avro, at local directory, HDFS, AWS S3, etc.
 - Convert binary format data to text format data like CSV
 - Support complex data type like array, map, struct, etc
 - Suport multiple platforms like Windows, MAC and Linux
 - Data analysis funcions like aggregate operations and checking data proportions
 - Code is extensible to involve other data format
 
## Usage
 - Use a published installer, or follow `Build` to build from source.
 - Installers are on [https://github.com/Eugene-Mark/bigdata-file-viewer/releases][1]. The latest release is v1.4. It has three unsigned packages: `BigdataFileViewer-1.4-macos-x86_64.dmg` for macOS Intel, `BigdataFileViewer-1.4-macos-aarch64.dmg` for macOS Apple Silicon, and `BigdataFileViewer-1.4-windows-x64.msi` for Windows x64. There is no Linux installer; Linux users build from source.
 - After building from source, invoke it by `java -jar BigdataFileViewer-1.3-SNAPSHOT-jar-with-dependencies.jar`
 - Open binary format file by "File" -> "Open". Currently, it can open Parquet (parquet suffix), ORC (orc suffix) and Avro (avro suffix). If no suffix specified, the tool will try to extract it as Parquet file
 - Set the maximum rows of each page by "View" -> `Input maximum row number` -> "Go"
 - Set visible properties by "View" -> "Add/Remove Properties"
 - Convert to CSV file by "File" -> "Save as" -> "CSV"
 - Check schema information by unfolding "Schema Information" panel
 
 [Click here for live demo][2]
 
 ## Build 
 - Use `mvn package` to build an all-in-one runnable jar. If you're using JDK11 or higher, using `mvn package -Pjava11` to include openJFX as Maven dependency directly. If you're using Mac with M1 chip, please make sure your JDK version is 17+ and please build with `mvn package -Pjava17`
 - Java 1.8 or higher is required
 - If you're using Java 1.8 or lower, make sure the Java has javafx bound. For example, I installed openjdk 1.8 on Ubuntu 18.04 and it has no javafx bound, then I installed it following guide [here][3]. 
 
 ## Screenshots
 
 ![Main page](resources/main-page.png)
 ![Data Proportions](resources/proportion-page.png)
 
 ## Limitation
 The INT96 data type is deprecated per [parqeut-mr][9], so please expect `java.lang.IllegalArgumentException: INT96 is deprecated.` if you're trying to open a parquet file contains INT96 data type. 
 
 ## Thanks
 Speicial thanks to [Meindert Deen][5], [sedzisz][6], [barabulkit][7], [marcomalva][8] who have contributed to the project.


[1]: https://github.com/Eugene-Mark/bigdata-file-viewer/releases
[2]: https://github.com/Eugene-Mark/bigdata-file-viewer/tree/master/resources/demo.gif
[3]: https://stackoverflow.com/a/56166582/3378204
[5]: https://github.com/mdeenah
[6]: https://github.com/sedzisz
[7]: https://github.com/barabulkit
[8]: https://github.com/marcomalva
[9]: https://issues.apache.org/jira/browse/PARQUET-1480
