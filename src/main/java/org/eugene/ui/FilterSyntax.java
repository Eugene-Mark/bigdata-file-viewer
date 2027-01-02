package org.eugene.ui;

import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Lexical hints only. DuckDB remains the authority on predicate validity. */
final class FilterSyntax {
    private static final Set<String> KEYWORDS = Set.of("AND", "OR", "NOT", "IN", "IS", "BETWEEN",
            "LIKE", "ILIKE", "ESCAPE", "TRUE", "FALSE", "NULL", "NULLIF", "DATE", "TIME",
            "TIMESTAMP", "TIMESTAMPTZ", "CAST", "AS", "DISTINCT", "FROM");
    private static final Set<String> DDL_KEYWORDS = Set.of("CREATE", "TABLE", "WITH", "ZONE");
    private static final Set<String> DDL_TYPES = Set.of("""
            BOOLEAN TINYINT SMALLINT INTEGER BIGINT HUGEINT UTINYINT USMALLINT UINTEGER UBIGINT UHUGEINT
            FLOAT DOUBLE DECIMAL VARCHAR BLOB BIT UUID DATE TIME TIMESTAMP TIMESTAMP_S TIMESTAMP_MS
            TIMESTAMP_NS TIMESTAMPTZ INTERVAL STRUCT MAP UNION ENUM JSON
            """.strip().split("\\s+"));
    // Generated from duckdb_keywords() and checked against the bundled driver in tests.
    // Keep native DuckDB initialization off the editor thread.
    static final Set<String> RESERVED = Set.of("""
            all analyse analyze and any array as asc asymmetric both case cast check collate column
            constraint create default deferrable desc describe distinct do else end except false fetch for
            foreign from group having in initially intersect into lambda lateral leading limit not null
            offset on only or order pivot pivot_longer pivot_wider placing primary qualify references
            returning select show some summarize symmetric table then to trailing true union unique
            unpivot using variadic when where window with
            """.strip().split("\\s+"));
    private static final Pattern SIMPLE = Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{N}_]*");
    private static final Pattern TOKEN = Pattern.compile(
            "(?<comment>--[^\\r\\n]*|/\\*(?s:.*?)(?:\\*/|\\z))"
            + "|(?<string>'(?:''|[^'])*+'?)"
            + "|(?<quoted>\"(?:\"\"|[^\"])*+\"?)"
            + "|(?<number>(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)"
            + "|(?<name>[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*)"
            + "|(?<operator>[+*/%=<>!~-]+)|(?<paren>[()\\[\\]])");

    private FilterSyntax() {}

    record Completion(int start, int end, List<String> names, boolean quoted) {
        String insertion(String name) {
            return identifier(name, quoted);
        }
    }

    static String identifier(String name, boolean quoted) {
        if (!quoted && SIMPLE.matcher(name).matches()
                && !RESERVED.contains(name.toLowerCase(Locale.ROOT))) return name;
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    static StyleSpans<Collection<String>> highlight(String text) {
        return highlight(text, false);
    }

    static StyleSpans<Collection<String>> highlightDdl(String text) {
        return highlight(text, true);
    }

    private static StyleSpans<Collection<String>> highlight(String text, boolean ddl) {
        var spans = new StyleSpansBuilder<Collection<String>>();
        var matcher = TOKEN.matcher(text);
        int end = 0;
        while (matcher.find()) {
            if (matcher.start() > end) spans.add(List.of("sql-column"), matcher.start() - end);
            String style;
            if (matcher.group("comment") != null) style = "sql-comment";
            else if (matcher.group("string") != null) style = "sql-string";
            else if (matcher.group("number") != null) style = "sql-number";
            else if (matcher.group("operator") != null) style = "sql-operator";
            else if (matcher.group("paren") != null) style = "sql-paren";
            else if (ddl && matcher.group("quoted") != null) style = "sql-identifier";
            else if (ddl && DDL_TYPES.contains(matcher.group())) style = "sql-type";
            else if (ddl && DDL_KEYWORDS.contains(matcher.group())) style = "sql-keyword";
            else if (keyword(matcher.group())) style = "sql-keyword";
            else style = "sql-column";
            spans.add(List.of(style), matcher.end() - matcher.start());
            end = matcher.end();
        }
        if (end < text.length() || text.isEmpty()) spans.add(List.of("sql-column"), text.length() - end);
        return spans.create();
    }

    private static boolean keyword(String word) {
        return KEYWORDS.contains(word.toUpperCase(Locale.ROOT));
    }

    static Completion complete(String text, int caret, List<String> columns) {
        var matcher = TOKEN.matcher(text);
        int start = caret, end = caret;
        String prefix = "";
        boolean quoted = false;
        while (matcher.find() && matcher.start() <= caret) {
            if (matcher.end() < caret) continue;
            String token = matcher.group();
            if (matcher.group("name") != null || matcher.group("quoted") != null) {
                start = matcher.start();
                end = matcher.end();
                prefix = text.substring(start, caret);
                if (prefix.startsWith("\"")) {
                    quoted = true;
                    if (end == caret && token.length() > 1 && token.endsWith("\"")) return null;
                    prefix = prefix.substring(1).replace("\"\"", "\"");
                } else if (keyword(prefix)) return null;
                if (start > 0 && text.charAt(start - 1) == '.') return null;
                break;
            }
            if (matcher.end() > caret && matcher.start() < caret) return null;
            if (matcher.end() == caret && (matcher.group("string") != null ||
                    matcher.group("comment") != null || matcher.group("number") != null)) return null;
        }
        if (prefix.isEmpty()) return null;
        var names = new ArrayList<String>();
        for (String column : columns) {
            if (!column.regionMatches(true, 0, prefix, 0, prefix.length())) continue;
            if (!quoted && column.equals(prefix) && caret == end) continue;
            names.add(column);
            if (names.size() == 8) break;
        }
        return names.isEmpty() ? null : new Completion(start, end, List.copyOf(names), quoted);
    }
}
