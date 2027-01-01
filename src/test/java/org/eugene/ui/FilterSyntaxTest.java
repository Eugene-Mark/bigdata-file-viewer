package org.eugene.ui;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class FilterSyntaxTest {
    private static final List<String> COLUMNS = List.of("priceCents", "productName", "status",
            "Order Date", "a\"b", "中文", "order", "user.name");

    private static void style(String text, String token, String expected) {
        var spans = FilterSyntax.highlight(text);
        assertEquals(text.length(), spans.length());
        int position = text.indexOf(token);
        for (var span : spans) {
            if (position < span.getLength()) {
                assertTrue(span.getStyle().contains("sql-" + expected));
                return;
            }
            position -= span.getLength();
        }
        fail(token);
    }

    @Test public void highlightsPredicatesAndLeavesQuotedStringsIntact() {
        String text = "(\"AND\" >= 1.2e-3 and status IN ('it''s OR', 'PAID')) /* abc */ -- 99";
        style(text, "AND", "column");
        style(text, ">=", "operator");
        style(text, "1.2e-3", "number");
        style(text, "and", "keyword");
        style(text, "OR", "string");
        style(text, "(", "paren");
        style(text, "abc", "comment");
        style(text, "99", "comment");
        style("flag IS NOT NULL", "NULL", "keyword");
        style("status = 'PA", "PA", "string");
        assertEquals(0, FilterSyntax.highlight("").length());
        assertEquals(8192, FilterSyntax.highlight("'" + "a".repeat(8191)).length());
    }

    @Test public void completesAtCaretWithoutChangingSurroundingText() {
        String text = "status IS NULL OR PRice > 10";
        var result = FilterSyntax.complete(text, text.indexOf("PR") + 2, COLUMNS, false);
        assertEquals(List.of("priceCents", "productName"), result.names());
        assertEquals("status IS NULL OR priceCents > 10", text.substring(0, result.start())
                + result.insertion(result.names().get(0)) + text.substring(result.end()));
        assertEquals("中文", FilterSyntax.complete("中", 1, COLUMNS, false).names().get(0));
    }

    @Test public void quotesAndEscapesColumnNames() {
        var result = FilterSyntax.complete("\"Order D", 8, COLUMNS, false);
        assertEquals(List.of("Order Date"), result.names());
        assertEquals("\"Order Date\"", result.insertion("Order Date"));
        assertEquals("\"a\"\"b\"", result.insertion("a\"b"));
        assertEquals("\"user.name\"", result.insertion("user.name"));
        assertEquals("\"order\"", result.insertion("order"));
    }

    @Test public void quotesOnlySpecialReservedOrExplicitlyQuotedColumns() {
        var plain = FilterSyntax.complete("pri", 3, COLUMNS, false);
        for (String name : List.of("priceCents", "status", "customer_id", "_id2", "中文")) {
            assertEquals(name, plain.insertion(name));
        }
        for (String name : List.of("Order Date", "OrDeR", "SELECT", "user.name", "2026_sales", "user-name")) {
            assertEquals("\"" + name + "\"", plain.insertion(name));
        }
        assertEquals("\"a\"\"b\"", plain.insertion("a\"b"));
        var explicit = FilterSyntax.complete("x AND \"pri", 10, COLUMNS, false);
        assertEquals("\"priceCents\"", explicit.insertion("priceCents"));
        assertEquals("\"status\"", FilterSyntax.complete("\"status", 7, COLUMNS, false).insertion("status"));
    }

    @Test public void reservedNamesMatchDuckDb() throws Exception {
        var names = new java.util.HashSet<String>();
        try (var db = new org.duckdb.DuckDBDriver().connect("jdbc:duckdb:", new java.util.Properties());
             var statement = db.createStatement();
             var rows = statement.executeQuery("SELECT keyword_name FROM duckdb_keywords() WHERE keyword_category='reserved'")) {
            while (rows.next()) names.add(rows.getString(1));
        }
        assertEquals(names, FilterSyntax.RESERVED);
    }

    @Test public void avoidsSuggestionsInStringsCommentsAndNumbers() {
        for (String text : List.of("'pri", "'x''pri", "-- pri", "/* pri", "1e3", "TRUE", "a.pri", "status", "")) {
            assertNull(text, FilterSyntax.complete(text, text.length(), COLUMNS, false));
        }
        assertNull(FilterSyntax.complete("status = 'pri'", 13, COLUMNS, true));
        assertEquals(COLUMNS, FilterSyntax.complete("", 0, COLUMNS, true).names());
        assertNull(FilterSyntax.complete("pri", 3, List.of("other"), false));
    }
}
