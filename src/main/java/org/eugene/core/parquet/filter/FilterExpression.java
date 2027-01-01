package org.eugene.core.parquet.filter;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;

/** DuckDB parses the expression. Only a single, scalar row predicate is executable. */
final class FilterExpression {
    private static final String SOURCE = "SELECT * FROM bdf_input";
    private static final Set<String> OPERATORS = Set.of(
            "+", "-", "*", "/", "%", "~~", "!~~", "~~*", "!~~*");
    private static final Set<String> CAST_TYPES = Set.of(
            "BOOLEAN", "DATE", "TIME", "TIMESTAMP", "TIMESTAMP_NS", "TIMESTAMP_TZ");
    private final JsonObject template;

    FilterExpression(Connection connection) throws SQLException {
        template = parse(connection, SOURCE);
    }

    String select(Connection connection, String expression) throws SQLException {
        if (expression == null || expression.isBlank()) throw new SQLException("Enter a filter condition.");
        if (expression.length() > 8192 || expression.indexOf(0) >= 0) {
            throw new SQLException("Invalid filter text (maximum 8192 characters, no NUL).");
        }
        String query = SOURCE + " WHERE (\n" + expression + "\n)";
        JsonObject node = parse(connection, query);
        JsonElement predicate = node.remove("where_clause");
        // Removing the predicate must leave the query template intact, ruling out UNION, ORDER BY and LIMIT.
        if (predicate == null || !template.equals(node)) throw unsupported();
        validate(predicate, 0);
        return query;
    }

    private static JsonObject parse(Connection connection, String query) throws SQLException {
        // Bind the query as text for parsing only. The AST shape depends on the DuckDB version.
        try (var stmt = connection.prepareStatement(
                "SELECT json_serialize_sql(?::VARCHAR, skip_empty := true, skip_null := true)")) {
            stmt.setString(1, query);
            try (var rs = stmt.executeQuery()) {
                if (!rs.next()) throw unsupported();
                JsonObject ast = JsonParser.parseString(rs.getString(1)).getAsJsonObject();
                if (ast.get("error").getAsBoolean()) {
                    throw new SQLException("Invalid filter: " + ast.get("error_message").getAsString());
                }
                var statements = ast.getAsJsonArray("statements");
                if (statements == null || statements.size() != 1) throw unsupported();
                var statement = statements.get(0).getAsJsonObject();
                if (statement.size() != 1 || !statement.has("node")) throw unsupported();
                return statement.getAsJsonObject("node");
            }
        }
    }

    private static void validate(JsonElement item, int depth) throws SQLException {
        if (depth > 64) throw new SQLException("Filter is too deeply nested.");
        if (item.isJsonArray()) {
            for (var child : item.getAsJsonArray()) validate(child, depth + 1);
        } else if (item.isJsonObject()) {
            var obj = item.getAsJsonObject();
            if (obj.has("class")) {
                switch (obj.get("class").getAsString()) {
                    case "CONSTANT", "COLUMN_REF", "COMPARISON", "CONJUNCTION", "BETWEEN" -> { }
                    case "FUNCTION" -> {
                        String name = obj.get("function_name").getAsString();
                        boolean operator = obj.get("is_operator").getAsBoolean();
                        if (operator ? !OPERATORS.contains(name) : !"nullif".equals(name)) throw unsupported();
                    }
                    case "OPERATOR" -> {
                        switch (obj.get("type").getAsString()) {
                            case "COMPARE_IN", "COMPARE_NOT_IN", "OPERATOR_IS_NULL", "OPERATOR_IS_NOT_NULL",
                                    "OPERATOR_NOT", "ARRAY_EXTRACT", "STRUCT_EXTRACT" -> { }
                            default -> throw unsupported();
                        }
                    }
                    case "CAST" -> {
                        if (!CAST_TYPES.contains(obj.getAsJsonObject("cast_type").get("id").getAsString())) {
                            throw unsupported();
                        }
                    }
                    default -> throw unsupported();
                }
            }
            for (var field : obj.entrySet()) validate(field.getValue(), depth + 1);
        }
    }

    private static SQLException unsupported() {
        return new SQLException("Use a single filter condition without SQL statements, unsupported functions or subqueries.");
    }
}
