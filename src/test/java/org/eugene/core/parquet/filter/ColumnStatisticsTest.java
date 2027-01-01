package org.eugene.core.parquet.filter;

import org.duckdb.DuckDBDriver;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class ColumnStatisticsTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();
    private Path file;

    @Before public void fixture() throws Exception {
        file = temp.getRoot().toPath().resolve("stats.parquet");
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("""
                    COPY (SELECT i AS id, (CASE WHEN mod(i, 2) = 0 THEN 1.25 END)::DECIMAL(12,2) AS "a""b",
                        CASE WHEN i < 2 THEN 'NULL' ELSE NULL END AS "order",
                        DATE '2026-01-01' + i::INT AS day_col, [i, i] AS items
                        FROM range(100001) t(i)) TO '%s' (FORMAT PARQUET)
                    """.formatted(file.toString().replace("'", "''")));
        }
    }

    @Test public void fullFileAndFilteredSummarySpanMultiplePages() throws Exception {
        try (var engine = new DuckDbFilterEngine(file)) {
            var all = engine.statistics("id", "", 100001, new FilterTask());
            assertEquals(100001, all.rows());
            assertTrue(all.approximate());
            assertEquals("5000050000", all.sum());
            var result = engine.statistics("id", "id < 205", 205, new FilterTask());
            assertEquals(205, result.rows());
            assertEquals(205L, result.distinct().longValue());
            assertFalse(result.approximate());
            assertEquals("0", result.minimum());
            assertEquals("204", result.maximum());
            assertEquals("102.0", result.mean());
            assertEquals("20910", result.sum());
        }
    }

    @Test public void quotesNamesAndPreservesNullsAndDecimalScale() throws Exception {
        try (var engine = new DuckDbFilterEngine(file)) {
            var stats = engine.statistics("a\"b", "id < 5", 5, new FilterTask());
            assertEquals(3, stats.present());
            assertEquals(2, stats.missing());
            assertEquals("3.75", stats.sum());
            var text = engine.statistics("order", "id < 10", 10, new FilterTask());
            assertEquals(2, text.present());
            assertEquals(1L, text.distinct().longValue());
            assertNull(text.mean());
            var date = engine.statistics("day_col", "id < 2", 2, new FilterTask());
            assertEquals("2026-01-02", date.maximum());
            assertNull(date.sum());
        }
    }

    @Test public void emptyAllNullAndNestedValues() throws Exception {
        try (var engine = new DuckDbFilterEngine(file)) {
            var empty = engine.statistics("id", "FALSE", 0, new FilterTask());
            assertEquals(0, empty.rows());
            assertNull(empty.sum());
            var absent = engine.statistics("a\"b", "id = 1", 1, new FilterTask());
            assertEquals(1, absent.missing());
            assertNull(absent.maximum());
            var nested = engine.statistics("items", "id < 9", 9, new FilterTask());
            assertEquals(9, nested.present());
            assertNull(nested.distinct());
        }
    }

    @Test public void rejectsUnknownColumnsInvalidPredicatesAndCancelledRequests() throws Exception {
        try (var engine = new DuckDbFilterEngine(file)) {
            assertThrows(SQLException.class, () -> engine.statistics("id),count(*", "", 1, new FilterTask()));
            assertThrows(SQLException.class, () -> engine.statistics("id", "true) LIMIT 1 --", 1, new FilterTask()));
            var task = new FilterTask();
            task.cancel();
            assertThrows(CancellationException.class, () -> engine.statistics("id", "", 1, task));
        }
    }

    @Test public void supersededAndCancelledCallbacksCannotOverwriteTheNewColumn() throws Exception {
        var source = ViewerRows.paged(new ParquetPages(new org.apache.hadoop.fs.Path(file.toUri())));
        var queue = new LinkedBlockingQueue<Runnable>();
        var results = new ArrayList<ColumnStatistics>();
        try (var session = new StatisticsSession(queue::add)) {
            session.request(source, "id", "", source.size(), results::add, e -> fail(e.toString()));
            var delayed = queue.poll(10, TimeUnit.SECONDS);
            assertNotNull(delayed);
            session.request(source, "order", "id < 5", 5, results::add, e -> fail(e.toString()));
            delayed.run();
            assertTrue(results.isEmpty());
            queue.poll(10, TimeUnit.SECONDS).run();
            assertEquals("VARCHAR", results.get(0).type());
            session.request(source, "id", "", source.size(), results::add, e -> fail(e.toString()));
            var cancelled = queue.poll(10, TimeUnit.SECONDS);
            session.cancel();
            cancelled.run();
            assertEquals(1, results.size());
        }
    }
}
