package org.eugene.core.parquet.filter;

import org.eugene.core.parquet.ParquetCompression;
import org.duckdb.DuckDBDriver;
import org.eugene.controller.ExportRows;
import org.eugene.controller.ParquetDataset;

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

/** One local Parquet file or dataset per engine. Call from a worker thread; close when the file is closed. */
public final class DuckDbFilterEngine implements AutoCloseable {
    public static final int PREVIEW_ROWS = 100;

    /** Only sorted pages carry their bounded list of physical row ids for typed page exports. */
    public record Preview(List<String> columns, List<List<String>> rows, List<Long> sourceRows) {
        public Preview(List<String> columns, List<List<String>> rows) {
            this(columns, rows, List.of());
        }

        public Preview {
            columns = List.copyOf(columns);
            sourceRows = List.copyOf(sourceRows);
            rows = rows.stream().map(row -> Collections.unmodifiableList(new ArrayList<>(row))).toList();
        }
    }

    private final Connection connection;
    private final FilterExpression filters;
    private final List<String> columns = new ArrayList<>();
    private final List<String> types = new ArrayList<>();
    private final String projection;
    private final String rowId;
    private final ColumnSort sort;
    private final Path workspace;
    private final ParquetDataset dataset;

    public DuckDbFilterEngine(Path file) throws IOException, SQLException {
        this(file, null, null);
    }

    DuckDbFilterEngine(Path file, Path output, ColumnSort sort) throws IOException, SQLException {
        this(file, output, sort, null);
    }

    public DuckDbFilterEngine(Path file, ParquetDataset dataset) throws IOException, SQLException {
        this(file, null, null, dataset);
    }

    DuckDbFilterEngine(Path file, Path output, ColumnSort sort, ParquetDataset dataset) throws IOException, SQLException {
        this.dataset = dataset;
        if (dataset != null) dataset.verify();
        Path path = file.toRealPath();
        if (dataset == null && !Files.isRegularFile(path)) throw new IOException("Expected a local Parquet file: " + path);
        this.sort = sort;
        var config = new Properties();
        config.setProperty(DuckDBDriver.JDBC_STREAM_RESULTS, "true");
        // Load the driver explicitly because packaging can change JDBC service discovery.
        connection = new DuckDBDriver().connect("jdbc:duckdb:", config);
        Path directory = null;
        try {
            if (sort != null) directory = Files.createTempDirectory("bdf-sort-").toRealPath();
            workspace = directory;
            String literal = configure(path, output);
            filters = new FilterExpression(connection);
            projection = displayProjection();
            rowId = createNumberedView(literal);
            if (sort != null && !columns.contains(sort.column())) throw new SQLException("Unknown sort column.");
        } catch (IOException | SQLException | RuntimeException | Error failure) {
            try {
                close(directory);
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
        String literal = dataset == null ? literal(path) : dataset.parts().stream()
                .map(part -> literal(part.file())).collect(java.util.stream.Collectors.joining(", "));
        try (var stmt = connection.createStatement()) {
            stmt.execute("SET threads = 2");
            stmt.execute("SET memory_limit = '256MB'");
            if (workspace == null) {
                stmt.execute("SET temp_directory = ''");
            } else {
                stmt.execute("SET temp_directory = " + literal(workspace.resolve("spill")));
                stmt.execute("SET allowed_directories = [" + literal(workspace) + "]");
            }
            stmt.execute("SET preserve_insertion_order = true");
            stmt.execute("SET TimeZone = 'UTC'");
            stmt.execute("SET ieee_floating_point_ops = false"); // Return NULL on division by zero.
            stmt.execute("SET autoinstall_known_extensions = false");
            stmt.execute("SET autoload_known_extensions = false");
            // No access outside the input, optional staged export and private sort workspace.
            String paths = output == null ? literal : literal + ", " + literal(output);
            stmt.execute("SET allowed_paths = [" + paths + "]");
            stmt.execute("SET enable_external_access = false");
            stmt.execute("SET lock_configuration = true");
            String input = dataset == null ? "SELECT * FROM read_parquet(" + literal + ", hive_partitioning = false)"
                    : datasetInput("[" + literal + "]", false);
            stmt.execute("CREATE VIEW bdf_input AS " + input);
            return literal;
        }
    }

    // Use the exact manifest order. Derive virtual columns only from paths below the selected root.
    private String datasetInput(String paths, boolean numbered) {
        String source = identifier(dataset.sourceColumn());
        String prefix = dataset.root().toString();
        if (!prefix.endsWith(java.io.File.separator)) prefix += java.io.File.separator;
        String relative = "substring(" + source + ", " + (prefix.codePointCount(0, prefix.length()) + 1) + ")";
        if (java.io.File.separatorChar != '/') relative = "replace(" + relative + ", chr(92), '/')";
        var sql = new StringBuilder("SELECT * EXCLUDE (").append(source).append(')');
        for (var key : dataset.partitions()) {
            int start = key.name().codePointCount(0, key.name().length()) + 2;
            sql.append(", nullif(substring(string_split(").append(relative).append(", '/')[").append(key.depth() + 1)
                    .append("], ").append(start).append("), '__HIVE_DEFAULT_PARTITION__') AS ").append(identifier(key.name()));
        }
        return sql.append(", ").append(relative).append(" AS ").append(source)
                .append(" FROM read_parquet(").append(paths)
                .append(", hive_partitioning = false, filename = '")
                .append(dataset.sourceColumn()).append(numbered ? "', file_row_number = true)" : "')").toString();
    }

    private String createNumberedView(String literal) throws SQLException {
        String id = "__bdf_row";
        while (columns.stream().anyMatch(id::equalsIgnoreCase)) id += "_";
        // A name collision disables DuckDB's virtual row numbers. Number the rows before filtering.
        String numbered = dataset != null || columns.stream().anyMatch("file_row_number"::equalsIgnoreCase)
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
                     boolean all, List<Long> pageIds, ParquetCompression compression, FilterTask task) throws SQLException {
        var fields = new StringJoiner(", ");
        selected.forEach(name -> fields.add(identifier(name)));
        // Deep OFFSET after ORDER BY can build a heap as large as the entire result.
        boolean indexedPage = !all && !pageIds.isEmpty();
        String from = indexedPage ? pageSource(pageIds) : source(predicate);
        String range = all || indexedPage ? "" : " LIMIT " + count + " OFFSET " + offset;
        // RowExporter already stages the file. A second temporary path is outside the allowlist.
        String sql = "COPY (SELECT " + fields + from + range + ") TO "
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

    private String orderBy() {
        return " ORDER BY bdf_input." + identifier(sort.column())
                + (sort.descending() ? " DESC" : " ASC") + " NULLS LAST, bdf_input." + rowId;
    }

    private String source(String expression) throws SQLException {
        String where = expression.isEmpty() ? "" : filters.where(connection, expression);
        if (sort == null) return " FROM bdf_input" + where;
        // Bind the user predicate against the original schema before exposing the internal row id.
        if (!where.isEmpty()) {
            try (var stmt = connection.createStatement()) {
                stmt.execute("EXPLAIN SELECT * FROM bdf_input" + where);
            }
        }
        return " FROM bdf_numbered AS bdf_input" + where + orderBy();
    }

    private Result sortedIndex(String expression, FilterTask task) throws SQLException {
        String sql = "CREATE TEMP TABLE bdf_order AS SELECT " + rowId + " AS id" + source(expression);
        try (var stmt = connection.createStatement()) {
            task.attach(stmt);
            try {
                stmt.execute(sql);
                task.check();
                try (var rs = stmt.executeQuery("SELECT count(*) FROM bdf_order")) {
                    rs.next();
                    return new Result(null, rs.getLong(1));
                }
            } finally {
                task.detach();
            }
        }
    }

    // DuckDB assigns contiguous rowids in the insertion order of the sorted query.
    private long[] sortedIds(long offset, int length, FilterTask task) throws SQLException {
        var ids = new long[length];
        String sql = "SELECT id FROM bdf_order WHERE rowid BETWEEN " + offset + " AND "
                + (offset + length - 1) + " ORDER BY rowid";
        try (var stmt = connection.createStatement()) {
            task.attach(stmt);
            try (var rs = stmt.executeQuery(sql)) {
                for (int i = 0; i < length; i++) {
                    if (!rs.next()) throw new SQLException("Incomplete sort index.");
                    ids[i] = rs.getLong(1);
                }
            } finally {
                task.detach();
            }
        }
        return ids;
    }

    /** One ordered scan, independent of the browsing connection and page index. */
    void stream(String expression, FilterTask task, ExportRows.Sink<List<String>> sink)
            throws SQLException, IOException {
        String sql = "SELECT " + projection + source(expression);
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
        return read(sql, task, List.of());
    }

    /** Scan matching row numbers once. The file must remain unchanged while the engine is open. */
    public Result index(String expression) throws SQLException {
        return index(expression, new FilterTask());
    }

    Result index(String expression, FilterTask task) throws SQLException {
        task.check();
        if (sort != null) return sortedIndex(expression, task);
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
        var matches = builder.build(task);
        return new Result(matches, matches.count());
    }

    /** Bound to this engine's connection. Pages are one-based, with at most 100 rows. */
    public final class Result {
        private final MatchIndex matches;

        private final long count;

        private Result(MatchIndex matches, long count) {
            this.matches = matches;
            this.count = count;
        }

        public long count() { return count; }

        public long pageCount() { return count() == 0 ? 0 : 1 + (count() - 1) / PREVIEW_ROWS; }

        public Preview page(long number) throws SQLException {
            return page(number, new FilterTask());
        }

        Preview page(long number, FilterTask task) throws SQLException {
            task.check();
            if (number < 1) throw new IllegalArgumentException("Pages start at 1");
            if (number > pageCount()) return new Preview(columns, List.of());
            long offset = (number - 1) * PREVIEW_ROWS;
            long[] ids = sort == null ? matches.rows(offset, PREVIEW_ROWS)
                    : sortedIds(offset, (int) Math.min(count - offset, PREVIEW_ROWS), task);
            var pageIds = java.util.Arrays.stream(ids).boxed().toList();
            Preview page = read("SELECT " + projection + pageSource(pageIds), task,
                    sort == null ? List.of() : pageIds);
            if (page.rows().size() != ids.length) throw new SQLException("Incomplete page. Reopen the file.");
            return page;
        }
    }

    private String pageSource(List<Long> ids) throws SQLException {
        var values = new StringJoiner(",");
        long min = ids.get(0), max = ids.get(0);
        for (long id : ids) {
            values.add(Long.toString(id));
            min = Math.min(min, id);
            max = Math.max(max, id);
        }
        // Restrict the scan to indexed rows, then restore the same total order within the page.
        String table = dataset == null ? "bdf_numbered" : pageFiles(ids);
        return " FROM " + table + " AS bdf_input WHERE " + rowId
                + " BETWEEN " + min + " AND " + max + " AND " + rowId + " IN (" + values + ")"
                + (sort == null ? " ORDER BY " + rowId : orderBy());
    }

    // A page touches at most PREVIEW_ROWS files. Number each from its original global offset.
    private String pageFiles(List<Long> ids) throws SQLException {
        var files = new java.util.TreeMap<Long, ParquetDataset.Part>();
        for (long id : ids) {
            var part = dataset.part(id);
            files.put(part.start(), part);
        }
        var result = new StringJoiner(" UNION ALL ", "(", ")");
        boolean nativeIds = columns.stream().noneMatch("file_row_number"::equalsIgnoreCase);
        String projection = nativeIds ? "* EXCLUDE (file_row_number), file_row_number" : "*, row_number() OVER () - 1";
        for (var part : files.values()) {
            try {
                dataset.verify(part);
            } catch (IOException error) {
                throw new SQLException("Cannot read " + part.relative() + ". Reopen the dataset.", error);
            }
            result.add("SELECT " + projection + " + " + part.start() + " AS " + rowId
                    + " FROM (" + datasetInput(literal(part.file()), nativeIds) + ") src");
        }
        return result.toString();
    }

    private Preview read(String sql, FilterTask task, List<Long> ids) throws SQLException {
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
        return new Preview(columns, rows, ids);
    }

    @Override
    public void close() throws SQLException {
        close(workspace);
    }

    private void close(Path directory) throws SQLException {
        try {
            connection.close();
        } finally {
            if (directory != null) {
                try (var paths = Files.walk(directory)) {
                    for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                } catch (IOException ex) {
                    throw new SQLException("Could not remove sort workspace", ex);
                }
            }
        }
    }
}
