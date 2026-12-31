package org.eugene.core.parquet.filter;

import org.duckdb.DuckDBDriver;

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
    private final String projection;

    public DuckDbFilterEngine(Path file) throws IOException, SQLException {
        Path path = file.toRealPath();
        if (!Files.isRegularFile(path)) throw new IOException("Expected a local Parquet file: " + path);
        var config = new Properties();
        config.setProperty(DuckDBDriver.JDBC_STREAM_RESULTS, "true");
        // 显式加载驱动，避免依赖打包后 JDBC ServiceLoader 的合并顺序。
        connection = new DuckDBDriver().connect("jdbc:duckdb:", config);
        try {
            configure(path);
            filters = new FilterExpression(connection);
            projection = displayProjection();
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                connection.close();
            } catch (SQLException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private void configure(Path path) throws SQLException {
        String literal = "'" + path.toString().replace("'", "''") + "'";
        try (var stmt = connection.createStatement()) {
            stmt.execute("SET threads = 2");
            stmt.execute("SET memory_limit = '256MB'");
            stmt.execute("SET temp_directory = ''");
            stmt.execute("SET preserve_insertion_order = true");
            stmt.execute("SET TimeZone = 'UTC'");
            stmt.execute("SET ieee_floating_point_ops = false"); // 除零返回 NULL
            stmt.execute("SET autoinstall_known_extensions = false");
            stmt.execute("SET autoload_known_extensions = false");
            // 必须先指定唯一可读文件，再关闭外部访问并锁定配置。
            stmt.execute("SET allowed_paths = [" + literal + "]");
            stmt.execute("SET enable_external_access = false");
            stmt.execute("SET lock_configuration = true");
            stmt.execute("CREATE VIEW bdf_input AS SELECT * FROM read_parquet("
                    + literal + ", hive_partitioning = false)");
        }
    }

    private String displayProjection() throws SQLException {
        var fields = new StringJoiner(", ");
        try (var stmt = connection.createStatement();
             var schema = stmt.executeQuery("DESCRIBE bdf_input")) {
            while (schema.next()) {
                String name = schema.getString(1);
                String type = schema.getString(2);
                columns.add(name);
                String column = "\"" + name.replace("\"", "\"\"") + "\"";
                // SQL 层格式化时间，避免 JDBC getString 按 JVM 默认时区再次转换。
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

    /** Accept a condition without WHERE. The first 100 matches are returned in file order. */
    public Preview preview(String expression) throws SQLException {
        String query = filters.select(connection, expression);
        var rows = new ArrayList<List<String>>(PREVIEW_ROWS);
        // 保留原始类型做过滤，再对首屏做展示转换。失败的 Statement 不复用。
        String sql = "SELECT " + projection + " FROM (" + query + "\n LIMIT " + PREVIEW_ROWS + ") AS hits";
        try (var stmt = connection.createStatement(); var rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                var row = new ArrayList<String>(columns.size());
                for (int i = 1; i <= columns.size(); i++) row.add(rs.getString(i));
                rows.add(row);
            }
        }
        return new Preview(columns, rows);
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
