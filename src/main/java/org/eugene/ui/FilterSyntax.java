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
    private static final Pattern TOKEN = Pattern.compile(
            "(?<comment>--[^\\r\\n]*|/\\*(?s:.*?)(?:\\*/|\\z))"
            + "|(?<string>'(?:''|[^'])*+'?)"
            + "|(?<quoted>\"(?:\"\"|[^\"])*+\"?)"
            + "|(?<number>(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)"
            + "|(?<name>[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*)"
            + "|(?<operator>[+*/%=<>!~-]+)|(?<paren>[()\\[\\]])");

    private FilterSyntax() {}

    record Completion(int start, int end, List<String> names) {
        String insertion(String name) {
            // 始终引用标识符，兼容保留字、空格、点号以及列名中的双引号。
            return "\"" + name.replace("\"", "\"\"") + "\"";
        }
    }

    static StyleSpans<Collection<String>> highlight(String text) {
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

    static Completion complete(String text, int caret, List<String> columns, boolean manual) {
        var matcher = TOKEN.matcher(text);
        int start = caret, end = caret;
        String prefix = "";
        while (matcher.find() && matcher.start() <= caret) {
            if (matcher.end() < caret) continue;
            String token = matcher.group();
            if (matcher.group("name") != null || matcher.group("quoted") != null) {
                start = matcher.start();
                end = matcher.end();
                prefix = text.substring(start, caret);
                if (prefix.startsWith("\"")) {
                    if (end == caret && token.length() > 1 && token.endsWith("\"")) return null;
                    prefix = prefix.substring(1).replace("\"\"", "\"");
                } else if (!manual && keyword(prefix)) return null;
                if (start > 0 && text.charAt(start - 1) == '.') return null;
                break;
            }
            if (matcher.end() > caret && matcher.start() < caret) return null;
            if (matcher.end() == caret && (matcher.group("string") != null ||
                    matcher.group("comment") != null || matcher.group("number") != null)) return null;
        }
        if (prefix.isEmpty() && !manual) return null;
        var names = new ArrayList<String>();
        for (String column : columns) {
            if (!column.regionMatches(true, 0, prefix, 0, prefix.length())) continue;
            if (!manual && column.equals(prefix) && caret == end) continue;
            names.add(column);
            if (names.size() == 8) break;
        }
        return names.isEmpty() ? null : new Completion(start, end, List.copyOf(names));
    }
}
