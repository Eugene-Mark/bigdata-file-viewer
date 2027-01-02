package org.eugene.core.parquet.filter;

import org.duckdb.DuckDBDriver;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.eugene.util.RowExporter;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Properties;
import java.util.stream.LongStream;

import static org.junit.Assert.*;

public class ColumnSortTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private Path file;
    private final ColumnSort sort = new ColumnSort("a\"b", true);

    @Before public void setup() throws Exception {
        file = temp.getRoot().toPath().resolve("rows.parquet");
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("""
                    COPY (SELECT i AS id, CASE WHEN i%%3=0 THEN NULL WHEN i%%3=1 THEN 2 ELSE 10 END AS "a""b",
                        -i AS file_row_number, i AS __bdf_row, i AS "select"
                        FROM range(615) t(i)) TO '%s' (FORMAT PARQUET)
                    """.formatted(file.toString().replace("'", "''")));
        }
    }

    @Test public void nativeNumbersStableTiesNullsLastAndQuotedIdentifiers() throws Exception {
        for (boolean desc : List.of(true, false)) {
            try (var engine = new DuckDbFilterEngine(file, null, new ColumnSort(sort.column(), desc))) {
                var result = engine.index("");
                assertEquals(615, result.count());
                for (int n : List.of(7, 1, 3, 5, 4, 6, 2)) {
                    int rank = (n - 1) * 100;
                    for (var row : result.page(n).rows()) {
                        int group = rank / 205;
                        int remainder = group == 2 ? 0 : desc ? 2 - group : 1 + group;
                        assertEquals(3 * (rank % 205) + remainder, Integer.parseInt(row.get(0)));
                        if (group == 2) assertNull(row.get(1));
                        rank++;
                    }
                }
            }
        }
        try (var engine = new DuckDbFilterEngine(file, null, new ColumnSort("select", true))) {
            assertEquals("614", engine.index("id > 10").page(1).rows().get(0).get(0));
        }
    }

    @Test public void rejectsUnknownColumnsAndInternalRowReferences() throws Exception {
        assertThrows(SQLException.class, () -> new DuckDbFilterEngine(file, null, new ColumnSort("missing", false)));
        try (var engine = new DuckDbFilterEngine(file, null, sort)) {
            assertThrows(SQLException.class, () -> engine.index("__bdf_row_ > 3"));
            assertThrows(SQLException.class, () -> engine.index("TRUE ORDER BY id"));
        }
    }

    @Test public void exportsSortedMatchesAndPageWithoutTheSortKey() throws Exception {
        var source = ViewerRows.paged(new ParquetPages(new org.apache.hadoop.fs.Path(file.toUri())));
        var predicate = "id < 306";
        FilterSession.Snapshot snapshot;
        try (var engine = new DuckDbFilterEngine(file, null, sort)) {
            var result = engine.index(predicate);
            snapshot = new FilterSession.Snapshot(FilterSession.State.READY, predicate, result.page(2),
                    2, result.count(), result.pageCount(), null, sort);
        }
        assertEquals(100, snapshot.page().sourceRows().size());
        var schema = snapshot.page().columns();
        var rows = new FilteredRows(source, snapshot, schema);
        var expected = LongStream.of(2, 1, 0).flatMap(r -> LongStream.range(0, 102).map(i -> i * 3 + r))
                .mapToObj(Long::toString).toList();
        for (boolean all : List.of(false, true)) {
            var values = all ? expected : expected.subList(100, 200);
            for (var format : List.of(RowExporter.Format.PARQUET, RowExporter.Format.CSV, RowExporter.Format.JSONL)) {
                var target = file.resolveSibling("out" + format.extension);
                RowExporter.write(target, rows, schema, new RowExporter.Options(format, all ? 0 : 100,
                        values.size(), List.of("id"), ",", false, false), progress -> {});
                if (format == RowExporter.Format.PARQUET) {
                    var output = ViewerRows.paged(new ParquetPages(new org.apache.hadoop.fs.Path(target.toUri())));
                    assertEquals(values, output.read(0, 400).stream().map(row -> row.get(0)).toList());
                } else {
                    assertEquals(format == RowExporter.Format.CSV ? values
                            : values.stream().map(id -> "{\"id\":" + id + "}").toList(), Files.readAllLines(target));
                }
            }
        }
    }
}
