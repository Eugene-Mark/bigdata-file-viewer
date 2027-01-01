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
import java.util.List;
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
                        DATE '2026-01-01' + i::INT AS day_col,
                        1704067200000 + i * 86400000 AS createdAtMillis,
                        TIMESTAMP '2024-01-01' + i * INTERVAL '1' HOUR AS ts,
                        (TIMESTAMP '2024-01-01' + i * INTERVAL '1' HOUR)::TIME AS clock_col,
                        mod(i, 2) = 0 AS flag, i + 9007199254740992 AS large_id, [i, i] AS items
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

    private ColumnDistribution distribution(String name, String predicate, boolean millis) throws Exception {
        try (var engine = new DuckDbFilterEngine(file)) {
            var stats = engine.statistics(name, predicate, 100001, new FilterTask());
            return engine.distribution(name, predicate, stats, millis, new FilterTask());
        }
    }

    @Test public void topTenBreaksTiesByValueAndExcludesNulls() throws Exception {
        var result = distribution("id", "id < 15", false);
        assertEquals(10, result.top().size());
        assertEquals("9", result.top().get(9).label());
        assertEquals(5, result.others());
        assertEquals(List.of(new ColumnDistribution.Entry("NULL", 2)), distribution("order", "", false).top());
        assertEquals(3, distribution("flag", "id < 5", false).top().get(0).count());
        assertTrue(distribution("order", "id > 5", false).top().isEmpty());
    }

    @Test public void numericBucketsIncludeMaximumAndPreserveEmptyIntervals() throws Exception {
        var result = distribution("id", "id <= 100", false);
        assertEquals(20, result.buckets().size());
        assertEquals(6, result.buckets().get(19).count());
        assertEquals(101, result.buckets().stream().mapToLong(ColumnDistribution.Entry::count).sum());
        assertEquals(50, Double.parseDouble(result.numeric().percentiles().get(1)), 0.001);
        assertEquals(Math.sqrt(850), Double.parseDouble(result.numeric().deviation()), 0.001);
        var large = distribution("large_id", "id IN (0, 2, 3)", false);
        assertEquals(List.of(1L, 0L, 1L, 1L), large.buckets().stream().map(ColumnDistribution.Entry::count).toList());
        var constant = distribution("a\"b", "id < 5", false);
        assertEquals(List.of(new ColumnDistribution.Entry("1.25", 3)), constant.buckets());
        assertEquals(0, Double.parseDouble(constant.numeric().deviation()), 0);
    }

    @Test public void calendarGapsAndAdaptiveIntervals() throws Exception {
        var result = distribution("day_col", "id IN (0, 2)", false);
        assertEquals(new ColumnDistribution.Entry("2026-01-02", 0,
                new ColumnDistribution.Range("2026-01-02", "2026-01-03")), result.buckets().get(1));
        var hours = distribution("clock_col", "id < 25", false);
        assertEquals(new ColumnDistribution.Entry("00:00", 2,
                new ColumnDistribution.Range("00:00", "01:00")), hours.buckets().get(0));
        var days = distribution("ts", "id < 25", false);
        assertEquals(new ColumnDistribution.Entry("2024-01-02", 1,
                new ColumnDistribution.Range("2024-01-02", "2024-01-03")), days.buckets().get(1));
        var months = distribution("createdAtMillis", "id < 60", true);
        assertEquals(new ColumnDistribution.Entry("2024-02", 29,
                new ColumnDistribution.Range("1706745600000", "1709251200000")), months.buckets().get(1));
        var years = distribution("day_col", "", false);
        assertTrue(years.buckets().size() <= 36);
        assertEquals(100001, years.buckets().stream().mapToLong(ColumnDistribution.Entry::count).sum());
    }

    @Test public void boundedQueriesAndCancellation() throws Exception {
        try (var engine = new DuckDbFilterEngine(file)) {
            var stats = new ColumnStatistics("BIGINT", 100001, 100001, 100001L, false,
                    "0", "100000", "50000", "5000050000");
            var result = engine.distribution("id", "", stats, false, new FilterTask());
            assertTrue(result.numeric().approximate());
            assertTrue(result.skippedTop());
            var manual = engine.distribution("id", "", stats, DistributionQuery.Mode.TOP_ONLY, new FilterTask());
            assertFalse(manual.skippedTop());
            assertEquals(10, manual.top().size());
            assertEquals(99991, manual.others());
            assertTrue(manual.buckets().isEmpty());
            assertNull(manual.numeric());
            var task = new FilterTask();
            task.cancel();
            assertThrows(CancellationException.class, () -> engine.distribution("id", "", stats, false, task));
            assertThrows(SQLException.class, () -> engine.distribution("id", "true) LIMIT 1 --", stats, false, new FilterTask()));
        }
    }

    @Test public void manualTopValuesHonorFiltersNullsAndCancellation() throws Exception {
        try (var engine = new DuckDbFilterEngine(file)) {
            var stats = engine.statistics("a\"b", "id < 5", 5, new FilterTask());
            var result = engine.distribution("a\"b", "id < 5", stats,
                    DistributionQuery.Mode.TOP_ONLY, new FilterTask());
            assertEquals(List.of(new ColumnDistribution.Entry("1.25", 3)), result.top());
            assertEquals(0, result.others());
            var cancelled = new FilterTask();
            cancelled.cancel();
            assertThrows(CancellationException.class, () -> engine.distribution("a\"b", "id < 5", stats,
                    DistributionQuery.Mode.TOP_ONLY, cancelled));
        }
    }
}
