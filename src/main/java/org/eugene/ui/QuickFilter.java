package org.eugene.ui;

import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.Type;
import org.eugene.core.parquet.filter.ColumnDistribution;
import org.eugene.core.parquet.filter.ColumnDistribution.Entry;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.stream.Collectors;

import static org.eugene.ui.FilterSyntax.identifier;

/** Construct predicates from raw data, never from formatted chart or table labels. */
final class QuickFilter {
    private QuickFilter() {}

    static String append(String existing, String condition) {
        String prior = existing.strip();
        if (prior.isEmpty()) return condition;
        // A trailing line comment must end before the closing parenthesis.
        return "(" + prior + (prior.contains("--") ? "\n" : "") + ") AND (" + condition + ")";
    }

    static boolean supported(Type field) {
        if (!field.isPrimitive() || field.isRepetition(Type.Repetition.REPEATED)) return false;
        var logical = field.getLogicalTypeAnnotation();
        return switch (field.asPrimitiveType().getPrimitiveTypeName()) {
            case BINARY, FIXED_LEN_BYTE_ARRAY -> logical instanceof LogicalTypeAnnotation.StringLogicalTypeAnnotation
                    || logical instanceof LogicalTypeAnnotation.EnumLogicalTypeAnnotation
                    || logical instanceof LogicalTypeAnnotation.DecimalLogicalTypeAnnotation;
            default -> true;
        };
    }

    static String cell(Type field, String raw, boolean filtered, boolean exclude) {
        var logical = field.getLogicalTypeAnnotation();
        String type = field.asPrimitiveType().getPrimitiveTypeName().name();
        if (logical instanceof LogicalTypeAnnotation.DecimalLogicalTypeAnnotation) type = "DECIMAL";
        if (logical instanceof LogicalTypeAnnotation.DateLogicalTypeAnnotation) {
            type = "DATE";
            if (!filtered && raw != null) raw = LocalDate.ofEpochDay(Long.parseLong(raw)).toString();
        } else if (logical instanceof LogicalTypeAnnotation.TimestampLogicalTypeAnnotation timestamp) {
            type = "TIMESTAMP";
            if (!filtered && raw != null) {
                var instant = instant(Long.parseLong(raw), timestamp.getUnit());
                raw = instant.atOffset(ZoneOffset.UTC).toLocalDateTime().toString();
            }
        } else if (logical instanceof LogicalTypeAnnotation.TimeLogicalTypeAnnotation time) {
            type = "TIME";
            if (!filtered && raw != null) {
                raw = LocalTime.ofInstant(instant(Long.parseLong(raw), time.getUnit()), ZoneOffset.UTC).toString();
            }
        } else if (!filtered && raw != null && logical instanceof LogicalTypeAnnotation.IntLogicalTypeAnnotation integer
                && !integer.isSigned()) {
            raw = integer.getBitWidth() == 64 ? Long.toUnsignedString(Long.parseLong(raw))
                    : Integer.toUnsignedString(Integer.parseInt(raw));
        }
        return equality(field.getName(), type, raw, exclude);
    }

    private static Instant instant(long ticks, LogicalTypeAnnotation.TimeUnit unit) {
        long perSecond = switch (unit) {
            case MILLIS -> 1_000;
            case MICROS -> 1_000_000;
            case NANOS -> 1_000_000_000;
        };
        return Instant.ofEpochSecond(ticks / perSecond, ticks % perSecond * (1_000_000_000 / perSecond));
    }

    static String equality(String name, String type, String raw, boolean exclude) {
        String column = identifier(name, false);
        if (raw == null) return column + (exclude ? " IS NOT NULL" : " IS NULL");
        return column + (exclude ? " IS DISTINCT FROM " : " = ") + literal(type, raw);
    }

    static String top(String name, String type, ColumnDistribution result, int index) {
        if (index < result.top().size()) return equality(name, type, result.top().get(index).label(), false);
        String excluded = result.top().stream().map(e -> literal(type, e.label())).collect(Collectors.joining(", "));
        return identifier(name, false) + " NOT IN (" + excluded + ")";
    }

    static String bucket(String name, String type, Entry entry) {
        var range = entry.range();
        if (range == null) return equality(name, type, entry.label(), false);
        String column = identifier(name, false);
        String lower = range.start() == null ? null : column + " >= " + literal(type, range.start());
        String upper = range.end() == null ? null : column + " < " + literal(type, range.end());
        if (lower == null) return upper;
        return upper == null ? lower : lower + " AND " + upper;
    }

    private static String literal(String type, String raw) {
        if ("BOOLEAN".equals(type)) return Boolean.parseBoolean(raw) ? "TRUE" : "FALSE";
        if ((type.endsWith("INT") || type.endsWith("INTEGER") || type.equals("INT32") || type.equals("INT64")
                || type.startsWith("DECIMAL") || type.equals("DOUBLE") || type.equals("FLOAT"))
                && raw.matches("-?[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")) return raw;
        if (raw.contains("\r") || raw.contains("\n")) {
            return "E'" + raw.replace("\\", "\\\\").replace("'", "''")
                    .replace("\r", "\\r").replace("\n", "\\n") + "'";
        }
        return "'" + raw.replace("'", "''") + "'";
    }
}
