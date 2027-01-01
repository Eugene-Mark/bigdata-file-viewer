package org.eugene.ui;

import org.duckdb.DuckDBDriver;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.eugene.core.parquet.filter.ColumnDistribution;
import org.eugene.core.parquet.filter.ColumnStatistics;
import org.eugene.core.parquet.filter.DuckDbFilterEngine;
import org.eugene.core.parquet.filter.StatisticsSession;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class QuickFilterTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();
    private ViewerRows rows;

    @Before public void fixture() throws Exception {
        var file = temp.getRoot().toPath().resolve("quick.parquet");
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("""
                    COPY (SELECT i AS id, CASE i WHEN 0 THEN NULL WHEN 1 THEN 'NULL'
                        WHEN 2 THEN 'O''Brien' WHEN 3 THEN '' WHEN 4 THEN 'x'' OR TRUE --'
                        WHEN 5 THEN 'a' || chr(13) || chr(10) || 'b'
                        ELSE i::VARCHAR END AS "a""b",
                        mod(i, 2) = 0 AS "order", mod(i, 4) AS quantity,
                        (i / 10)::FLOAT AS price, (i / 10)::DECIMAL(12,2) AS amount,
                        1704067200000 + i * 86400000 AS createdAtMillis,
                        DATE '2024-01-01' + i::INT AS day_col,
                        TIMESTAMP '2024-01-01' + i * INTERVAL '1' HOUR AS ts,
                        (TIMESTAMP '2024-01-01' + i * INTERVAL '1' HOUR)::TIME AS clock_col,
                        i + 9007199254740992 AS large_id, [i] AS items
                        FROM range(60) t(i)) TO '%s' (FORMAT PARQUET)
                    """.formatted(file.toString().replace("'", "''")));
        }
        rows = ViewerRows.paged(new ParquetPages(new org.apache.hadoop.fs.Path(file.toUri())));
    }

    @Test public void stringNullAndExclusionKeepTheirSqlSemantics() throws Exception {
        var field = rows.parquetSchema().getType("a\"b");
        assertEquals("\"a\"\"b\" IS NULL", QuickFilter.cell(field, null, false, false));
        assertEquals("\"a\"\"b\" = 'O''Brien'", QuickFilter.cell(field, "O'Brien", false, false));
        assertEquals("\"order\" = TRUE", QuickFilter.cell(rows.parquetSchema().getType("order"), "true", false, false));
        assertFalse(QuickFilter.supported(rows.parquetSchema().getType("items")));
        try (var engine = new DuckDbFilterEngine(rows.localFile())) {
            for (var row : rows.read(0, 6)) {
                assertEquals(1, engine.index(QuickFilter.cell(field, row.get(1), false, false)).count());
                assertEquals(59, engine.index(QuickFilter.cell(field, row.get(1), false, true)).count());
            }
            assertEquals(1, engine.index(QuickFilter.append("id = 1 OR id = 2 -- comment",
                    QuickFilter.cell(field, "NULL", false, true))).count());
        }
    }

    @Test public void unfilteredAndFilteredGridValuesSelectTheSameRecords() throws Exception {
        try (var engine = new DuckDbFilterEngine(rows.localFile())) {
            var first = rows.read(1, 1).get(0);
            var filtered = engine.preview("id = 1").rows().get(0);
            for (String name : List.of("price", "amount", "day_col", "ts", "clock_col", "large_id")) {
                var schema = rows.parquetSchema();
                int index = schema.getFieldIndex(name);
                var field = schema.getType(index);
                for (boolean active : List.of(true, false)) {
                    String value = (active ? filtered : first).get(index);
                    var predicate = QuickFilter.cell(field, value, active, false);
                    assertEquals(predicate, 1, engine.index(predicate + " AND id = 1").count());
                }
            }
        }
    }

    @Test public void topOthersAndBucketsRoundTripThroughFilterEngine() throws Exception {
        try (var session = new StatisticsSession(Runnable::run);
             var engine = new DuckDbFilterEngine(rows.localFile())) {
            String prior = "id < 55 OR id = 59";
            for (String name : List.of("a\"b", "order", "quantity", "price", "amount", "createdAtMillis",
                    "day_col", "ts", "clock_col", "large_id")) {
                var stats = new CompletableFuture<ColumnStatistics>();
                session.request(rows, name, prior, 56, stats::complete, stats::completeExceptionally);
                var summary = stats.get(10, TimeUnit.SECONDS);
                var future = new CompletableFuture<ColumnDistribution>();
                session.distribution(rows, name, prior, summary, name.equals("createdAtMillis"),
                        future::complete, future::completeExceptionally);
                var result = future.get(10, TimeUnit.SECONDS);
                for (var bucket : result.buckets()) {
                    String condition = QuickFilter.append(prior, QuickFilter.bucket(name, summary.type(), bucket));
                    assertEquals(condition, bucket.count(), engine.index(condition).count());
                }
                int size = result.top().size();
                for (int i = 0; i < size + (result.others() > 0 ? 1 : 0); i++) {
                    String condition = QuickFilter.append(prior, QuickFilter.top(name, summary.type(), result, i));
                    assertEquals(condition, i < size ? result.top().get(i).count() : result.others(),
                            engine.index(condition).count());
                }
            }
        }
    }
}
