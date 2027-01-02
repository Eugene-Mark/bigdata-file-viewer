package org.eugene.core.parquet.filter;

import org.eugene.core.parquet.ParquetCompression;
import org.duckdb.DuckDBDriver;
import org.eugene.controller.ExportRows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.StringJoiner;

/** One local Parquet file per engine. Call from a worker thread; close when the file is closed. */
public final class DuckDbFilterEngine implements AutoCloseable {
    public static final int PREVIEW_ROWS = 100;

    /** Detached display values. SQL NULL stays null even when a string contains the text "NULL". */
    public record Preview(List<String> columns, List<List<String>> rows) {
        public Preview {
            columns = List.copyOf(columns);
            rows = rows.stream().map(row -> Collections.unmodifiableList(new ArrayList<>(row))).toList();
        }
    }

    private final Connection connection;
    private final FilterExpression filters;
    private final List<String> columns = new ArrayList<>();
    private final List<String> types = new ArrayList<>();
    private final String projection;
    private final String rowId;

    public DuckDbFilterEngine(Path file) throws IOException, SQLException {
        this(file, null);
    }

    DuckDbFilterEngine(Path file, Path output) throws IOException, SQLException {
        Path path = file.toRealPath();
        if (!Files.isRegularFile(path)) throw new IOException("Expected a local Parquet file: " + path);
        var config = new Properties();
        config.setProperty(DuckDBDriver.JDBC_STREAM_RESULTS, "true");
        // Load the driver explicitly because packaging can change JDBC service discovery.
        connection = new DuckDBDriver().connect("jdbc:duckdb:", config);
        try {
            String literal = configure(path, output);
            filters = new FilterExpression(connection);
            projection = displayProjection();
            rowId = createNumberedView(literal);
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                connection.close();
            } catch (SQLException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static String literal(Path path) {
        return "'" + path.toString().replace("'", "''") + "'";
    }

    private static String identifier(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private String configure(Path path, Path output) throws SQLException {
        String literal = literal(path);
        try (var stmt = connection.createStatement()) {
            stmt.execute("SET threads = 2");
            stmt.execute("SET memory_limit = '256MB'");
            stmt.execute("SET temp_directory = ''");
            stmt.execute("SET preserve_insertion_order = true");
            stmt.execute("SET TimeZone = 'UTC'");
            stmt.execute("SET ieee_floating_point_ops = false"); // Return NULL on division by zero.
            stmt.execute("SET autoinstall_known_extensions = false");
            stmt.execute("SET autoload_known_extensions = false");
            // Allow only the input and optional export staging file before disabling external access and locking the configuration.
            String paths = output == null ? literal : literal + ", " + literal(output);
            stmt.execute("SET allowed_paths = [" + paths + "]");
            stmt.execute("SET enable_external_access = false");
            stmt.execute("SET lock_configuration = true");
            stmt.execute("CREATE VIEW bdf_input AS SELECT * FROM read_parquet("
                    + literal + ", hive_partitioning = false)");
            return literal;
        }
    }

    private String createNumberedView(String literal) throws SQLException {
        String id = "__bdf_row";
        while (columns.stream().anyMatch(id::equalsIgnoreCase)) id += "_";
        // A name collision disables DuckDB's virtual row numbers. Number the rows before filtering.
        String numbered = columns.stream().anyMatch("file_row_number"::equalsIgnoreCase)
                ? "SELECT *, row_number() OVER () - 1 AS " + id + " FROM bdf_input"
                : "SELECT * RENAME (file_row_number AS " + id + ") FROM read_parquet("
                    + literal + ", hive_partitioning = false, file_row_number = true)";
        try (var stmt = connection.createStatement()) {
            stmt.execute("CREATE VIEW bdf_numbered AS " + numbered);
        }
        return id;
    }

    private String displayProjection() throws SQLException {
        var fields = new StringJoiner(", ");
        try (var stmt = connection.createStatement();
             var schema = stmt.executeQuery("DESCRIBE bdf_input")) {
            while (schema.next()) {
                String name = schema.getString(1);
                String type = schema.getString(2);
                columns.add(name);
                types.add(type);
                String column = identifier(name);
                // Format timestamps in SQL to avoid a second conversion to the JVM time zone.
                String value;
                if (type.startsWith("STRUCT(") || type.startsWith("MAP(") || type.endsWith("]")) {
                    value = "to_json(" + column + ")";
                } else if (type.equals("BLOB")) {
                    value = "lower(hex(" + column + "))";
                } else {
                    value = "CAST(" + column + " AS VARCHAR)";
                }
                fields.add(value);
            }
        }
        return fields.toString();
    }

    public String createTableSql(String name) {
        var fields = new StringJoiner(",\n", "CREATE TABLE " + identifier(name) + " (\n", "\n);");
        for (int i = 0; i < columns.size(); i++) {
            fields.add("    " + identifier(columns.get(i)) + " " + types.get(i));
        }
        return fields.toString();
    }

    long copyParquet(Path output, List<String> selected, String predicate, long offset, long count,
                     boolean all, ParquetCompression compression, FilterTask task) throws SQLException {
        var fields = new StringJoiner(", ");
        selected.forEach(name -> fields.add(identifier(name)));
        String where = predicate.isEmpty() ? "" : filters.where(connection, predicate);
        String range = all ? "" : " LIMIT " + count + " OFFSET " + offset;
        // RowExporter already stages the file. A second temporary path is outside the allowlist.
        String sql = "COPY (SELECT " + fields + " FROM bdf_input" + where + range + ") TO "
                + literal(output) + " (FORMAT PARQUET, USE_TMP_FILE false, COMPRESSION " + compression.name() + ","
                + " ROW_GROUP_SIZE 16384, RETURN_STATS)";
        try (var stmt = connection.createStatement()) {
            task.attach(stmt);
            try (var result = stmt.executeQuery(sql)) {
                task.check();
                if (!result.next()) throw new SQLException("Missing Parquet export row count.");
                return result.getLong("count");
            } finally {
                task.detach();
            }
        }
    }

    List<String> columnTypes(List<String> expected) throws IOException {
        if (!columns.equals(expected)) throw new IOException("Filter columns changed. Reopen the file.");
        return List.copyOf(types);
    }

    ColumnStatistics statistics(String name, String predicate, long expectedRows, FilterTask task)
            throws SQLException {
        task.check();
        int index = columns.indexOf(name);
        if (index < 0) throw new SQLException("Unknown column. Reopen the file.");
        String column = identifier(name);
        String type = types.get(index);
        boolean numeric = ColumnStatistics.numeric(type);
        boolean ordered = numeric || type.equals("DATE") || (type.startsWith("TIME") && !type.endsWith("]"));
        boolean scalar = ordered || type.equals("VARCHAR") || type.equals("BOOLEAN") || type.equals("UUID");
        // Bound the distinct hash table on large inputs, even for unique identifiers.
        boolean approximate = scalar && !type.equals("BOOLEAN") && expectedRows > 100_000;
        String distinct = !scalar ? "NULL" : approximate ? "approx_count_distinct(" + column + ")"
                : "count(DISTINCT " + column + ")";
        String range = ordered ? "min(" + column + ")::VARCHAR, max(" + column + ")::VARCHAR" : "NULL, NULL";
        String totals = numeric ? "avg(" + column + ")::VARCHAR, sum(" + column + ")::VARCHAR" : "NULL, NULL";
        String where = predicate.isEmpty() ? "" : filters.where(connection, predicate);
        String sql = "SELECT count(*), count(" + column + "), " + distinct + ", " + range + ", " + totals
                + " FROM bdf_input" + where;
        try (var stmt = connection.createStatement()) {
            task.attach(stmt);
            try (var result = stmt.executeQuery(sql)) {
                task.check();
                if (!result.next()) throw new SQLException("Missing statistics result");
                return new ColumnStatistics(type, result.getLong(1), result.getLong(2),
                        scalar ? result.getLong(3) : null, approximate, result.getString(4),
                        result.getString(5), result.getString(6), result.getString(7));
            } finally {
                task.detach();
            }
        }
    }

    ColumnDistribution distribution(String name, String predicate, ColumnStatistics stats,
                                    boolean unixMillis, FilterTask task) throws SQLException {
        return distribution(name, predicate, stats, unixMillis
                ? DistributionQuery.Mode.UNIX_MILLIS : DistributionQuery.Mode.DEFAULT, task);
    }

    ColumnDistribution distribution(String name, String predicate, ColumnStatistics stats,
                                    DistributionQuery.Mode mode, FilterTask task) throws SQLException {
        task.check();
        int index = columns.indexOf(name);
        if (index < 0 || !types.get(index).equals(stats.type())) throw new SQLException("Column changed.");
        String column = identifier(name);
        String where = predicate.isEmpty() ? "" : filters.where(connection, predicate);
        String from = " FROM (SELECT " + column + " AS v FROM bdf_input" + where + ") src WHERE v IS NOT NULL";
        try (var stmt = connection.createStatement()) {
            task.attach(stmt);
            try {
                return new DistributionQuery(stmt, from, task).read(stats, mode);
            } finally {
                task.detach();
            }
        }
    }

    /** One ordered scan, independent of the browsing connection and page index. */
    void stream(String expression, FilterTask task, ExportRows.Sink<List<String>> sink)
            throws SQLException, IOException {
        String sql = "SELECT " + projection + " FROM bdf_input" + filters.where(connection, expression);
        try (var stmt = connection.createStatement()) {
            task.attach(stmt);
            try (var rs = stmt.executeQuery(sql)) {
                while (rs.next()) {
                    task.check();
                    sink.write(readRow(rs));
                }
            } finally {
                task.detach();
            }
        }
    }

    private List<String> readRow(java.sql.ResultSet rs) throws SQLException {
        var row = new ArrayList<String>(columns.size());
        for (int i = 1; i <= columns.size(); i++) row.add(rs.getString(i));
        return row;
    }

    /** Accept a condition without WHERE. The first 100 matches are returned in file order. */
    public Preview preview(String expression) throws SQLException {
        return preview(expression, new FilterTask());
    }

    Preview preview(String expression, FilterTask task) throws SQLException {
        task.check();
        String query = "SELECT * FROM bdf_input" + filters.where(connection, expression);
        // Filter on native types before formatting the preview. Discard failed statements.
        String sql = "SELECT " + projection + " FROM (" + query + "\n LIMIT " + PREVIEW_ROWS + ") AS hits";
        return read(sql, task);
    }

    /** Scan matching row numbers once. The file must remain unchanged while the engine is open. */
    public Result index(String expression) throws SQLException {
        return index(expression, new FilterTask());
    }

    Result index(String expression, FilterTask task) throws SQLException {
        task.check();
        String where = filters.where(connection, expression);
        var builder = new MatchIndex.Builder();
        try (var stmt = connection.createStatement()) {
            // Keep internal row numbers out of the predicate's scope.
            stmt.execute("EXPLAIN SELECT * FROM bdf_input" + where);
            String sql = "SELECT " + rowId + " FROM bdf_numbered AS bdf_input" + where;
            task.attach(stmt);
            try (var rs = stmt.executeQuery(sql)) {
                while (rs.next()) {
                    task.check();
                    builder.add(rs.getLong(1));
                }
            } finally {
                task.detach();
            }
        }
        task.check();
        return new Result(builder.build(task));
    }

    /** Bound to this engine's connection. Pages are one-based, with at most 100 rows. */
    public final class Result {
        private final MatchIndex matches;

        private Result(MatchIndex matches) { this.matches = matches; }

        public long count() { return matches.count(); }

        public long pageCount() { return count() == 0 ? 0 : 1 + (count() - 1) / PREVIEW_ROWS; }

        public Preview page(long number) throws SQLException {
            return page(number, new FilterTask());
        }

        Preview page(long number, FilterTask task) throws SQLException {
            task.check();
            if (number < 1) throw new IllegalArgumentException("Pages start at 1");
            if (number > pageCount()) return new Preview(columns, List.of());
            long[] ids = matches.rows((number - 1) * PREVIEW_ROWS, PREVIEW_ROWS);
            var values = new StringJoiner(",");
            for (long id : ids) values.add(Long.toString(id));
            // The range skips unrelated row groups, IN selects exact rows, and ORDER BY restores file order.
            String sql = "SELECT " + projection + " FROM bdf_numbered WHERE " + rowId
                    + " BETWEEN " + ids[0] + " AND " + ids[ids.length - 1]
                    + " AND " + rowId + " IN (" + values + ") ORDER BY " + rowId;
            Preview page = read(sql, task);
            if (page.rows().size() != ids.length) throw new SQLException("Incomplete page. Reopen the file.");
            return page;
        }
    }

    private Preview read(String sql, FilterTask task) throws SQLException {
        var rows = new ArrayList<List<String>>(PREVIEW_ROWS);
        try (var stmt = connection.createStatement()) {
            task.attach(stmt);
            try (var rs = stmt.executeQuery(sql)) {
                while (rs.next()) {
                    task.check();
                    rows.add(readRow(rs));
                }
            } finally {
                task.detach();
            }
        }
        return new Preview(columns, rows);
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
