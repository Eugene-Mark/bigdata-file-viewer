package org.eugene.core.parquet.filter;

import org.duckdb.DuckDBDriver;
import org.eugene.controller.ParquetDataset;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.eugene.util.RowExporter;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.LongStream;

import static org.junit.Assert.*;

public class ParquetDatasetTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private Path root, first, last;
    private ParquetDataset dataset;

    private Path write(String name, String sql) throws Exception {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("COPY (" + sql + ") TO '" + file.toString().replace("'", "''") + "' (FORMAT PARQUET)");
        }
        return file;
    }

    private Path part(String name, int start, int end) throws Exception {
        return write(name, "SELECT i AS id, i % 2 AS flag, -i AS file_row_number FROM range("
                + start + "," + end + ") t(i)");
    }

    @Before public void setup() throws Exception {
        root = temp.newFolder("team's orders").toPath().toRealPath();
        first = part("year=2026/month=01/part.parquet", 0, 117);
        Path empty = part("year=2026/month=02/part.parquet", 0, 0);
        last = part("year=2026/month=03/part.parquet", 117, 315);
        dataset = new ParquetDataset(root, List.of(last, empty, first));
    }

    @Test public void pageAcrossEmptyFileAndFilterWithGlobalIds() throws Exception {
        var source = new ViewerRows(dataset);
        assertEquals(315, source.size());
        var rows = source.read(116, 2);
        assertEquals("01", rows.get(0).get(4));
        assertEquals(List.of("117","1","-117","2026","03","year=2026/month=03/part.parquet"), rows.get(1));
        assertTrue(source.read(315, 100).isEmpty());
        try (var db = new DuckDbFilterEngine(root, dataset)) {
            var index = db.index("flag = 1");
            assertEquals(157, index.count());
            assertEquals(db.preview("flag = 1").rows(), index.page(1).rows());
            assertEquals("201", index.page(2).rows().get(0).get(0));
            assertEquals(rows.get(1), db.preview("month = '03'").rows().get(0));
            assertEquals(198, db.index("\"Source File\" LIKE '%month=03/%'").count());
            assertEquals(198, db.statistics("id", "month = '03'", 198, new FilterTask()).rows());
        }
    }

    @Test public void stableSortAndExportAcrossFiles() throws Exception {
        var source = new ViewerRows(dataset);
        var sort = new ColumnSort("flag", false);
        try (var db = new DuckDbFilterEngine(root, null, sort, dataset)) {
            var index = db.index("");
            var page = index.page(2);
            var expected = LongStream.concat(LongStream.range(0, 158).map(i -> 2*i),
                    LongStream.range(0, 157).map(i -> 2*i+1)).skip(100).limit(100).mapToObj(Long::toString).toList();
            assertEquals(expected, page.rows().stream().map(r -> r.get(0)).toList());
            var snapshot = new FilterSession.Snapshot(FilterSession.State.READY, "", page, 2,
                    index.count(), index.pageCount(), null, sort);
            var sorted = new FilteredRows(source, snapshot, page.columns());
            var out = root.resolve("out.parquet");
            var opts = new RowExporter.Options(RowExporter.Format.PARQUET, 100, 100,
                    List.of("id", "month"), ",", false, false);
            assertThrows(IOException.class, () -> RowExporter.write(last, sorted, page.columns(), opts, n -> {}));
            RowExporter.write(out, sorted, page.columns(), opts, n -> {});
            var result = new ParquetPages(new org.apache.hadoop.fs.Path(out.toUri())).read(0, 100);
            assertEquals(expected, result.stream().map(r -> r.get(0)).toList());
            assertEquals("03", result.get(0).get(1));
            assertEquals("01", result.get(58).get(1));
            assertEquals(315, index.count());
        }
    }

    @Test public void typedAndDisplayExportIncludeVirtualValues() throws Exception {
        var source = new ViewerRows(dataset);
        var cols = dataset.schema().getFields().stream().map(f -> f.getName()).toList();
        for (var format : List.of(RowExporter.Format.JSONL, RowExporter.Format.CSV, RowExporter.Format.PARQUET)) {
            Path output = root.resolve("page" + format.extension);
            RowExporter.write(output, source, cols, new RowExporter.Options(format, 116, 2,
                    List.of("id", "month"), ",", false, false), n -> {});
            if (format == RowExporter.Format.PARQUET) {
                var data = new ParquetPages(new org.apache.hadoop.fs.Path(output.toUri())).read(0, 2);
                assertEquals(List.of("117","03"), data.get(1));
            } else assertEquals(format == RowExporter.Format.CSV ? "117,03" : "{\"id\":117,\"month\":\"03\"}",
                    Files.readAllLines(output).get(1));
        }
    }

    @Test public void nativeIdsAcrossRowGroupsAndNameCollisions() throws Exception {
        String sql = "SELECT i AS id, -i AS \"Source File\", i AS __bdf_row FROM range(";
        var a = write("north/a.parquet", sql + "0, 130100) t(i)");
        var b = write("south/b.parquet", sql + "130100, 260200) t(i)");
        var set = new ParquetDataset(root, List.of(b, a));
        assertEquals("Source File_", set.sourceColumn());
        try (var db = new DuckDbFilterEngine(root, null, new ColumnSort("id", true), set)) {
            var index = db.index("id >= 130030 AND id < 130170");
            assertEquals(140, index.count());
            var firstPage = index.page(1);
            assertEquals("south/b.parquet", firstPage.rows().get(69).get(3));
            assertEquals("north/a.parquet", firstPage.rows().get(70).get(3));
            assertEquals("130030", index.page(2).rows().get(39).get(0));
        }
    }

    @Test public void partitionNullsAndSpecialPaths() throws Exception {
        var f = part("city=__HIVE_DEFAULT_PARTITION__/a'b.parquet", 0, 1);
        var g = part("city=New York/data.parquet", 1, 2);
        var set = new ParquetDataset(root, List.of(f, g));
        try (var db = new DuckDbFilterEngine(root, set)) {
            assertEquals(new ViewerRows(set).read(0, 2), db.index("TRUE").page(1).rows());
            assertEquals(1, db.index("city IS NULL").count());
            assertEquals(1, db.index("city = 'New York'").count());
        }
    }

    @Test public void validateBeforePublishing() throws Exception {
        var broken = Files.writeString(root.resolve("broken.parquet"), "invalid");
        assertEquals(1, new ParquetDataset(root, List.of(first, broken)).skipped().size());
        var other = write("other.parquet", "SELECT 1 AS x");
        assertThrows(IOException.class, () -> new ParquetDataset(root, List.of(first, other)));
        assertThrows(IOException.class, () -> new ParquetDataset(root, List.of(first, root.resolve("x.orc"))));
        assertThrows(IOException.class, () -> new ParquetDataset(root, List.of(first, part("x.parquet", 0, 1))));
        Files.delete(last);
        assertThrows(IOException.class, dataset::verify);
    }
}
