package org.eugene.controller;

import org.apache.parquet.example.data.Group;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.DecimalLogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.ListLogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.MapLogicalTypeAnnotation;
import org.apache.parquet.schema.Type;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.apache.parquet.schema.Type.Repetition.REPEATED;

/** Convert one Parquet field before any table formatting. */
enum ParquetValues {
    DISPLAY, EXPORT;

    Object field(Group group, int index) {
        Type type = group.getType().getType(index);
        int count = group.getFieldRepetitionCount(index);
        if (!type.isRepetition(REPEATED)) {
            return count == 0 ? null : value(group, index, 0, type);
        }
        List<Object> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            items.add(value(group, index, i, type));
        }
        return items;
    }

    private Object value(Group group, int index, int occurrence, Type type) {
        if (!type.isPrimitive()) return nested(group.getGroup(index, occurrence));
        var physical = type.asPrimitiveType().getPrimitiveTypeName();
        if (type.getLogicalTypeAnnotation() instanceof DecimalLogicalTypeAnnotation decimal) {
            BigInteger unscaled = switch (physical) {
                case INT32 -> BigInteger.valueOf(group.getInteger(index, occurrence));
                case INT64 -> BigInteger.valueOf(group.getLong(index, occurrence));
                default -> new BigInteger(group.getBinary(index, occurrence).getBytes());
            };
            return new BigDecimal(unscaled, decimal.getScale());
        }
        if (this == EXPORT && type.getLogicalTypeAnnotation() instanceof LogicalTypeAnnotation.TimestampLogicalTypeAnnotation ts) {
            long ticks = group.getLong(index, occurrence);
            long perSecond = switch (ts.getUnit()) {
                case MILLIS -> 1_000L;
                case MICROS -> 1_000_000L;
                case NANOS -> 1_000_000_000L;
            };
            var instant = Instant.ofEpochSecond(ticks / perSecond, (ticks % perSecond) * (1_000_000_000L / perSecond));
            return ts.isAdjustedToUTC() ? instant.toString()
                    : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(instant.atOffset(ZoneOffset.UTC));
        }
        return switch (physical) {
            case BOOLEAN -> group.getBoolean(index, occurrence);
            case INT32 -> group.getInteger(index, occurrence);
            case INT64 -> group.getLong(index, occurrence);
            case FLOAT -> {
                float number = group.getFloat(index, occurrence);
                yield Float.isFinite(number) ? number : Float.toString(number);
            }
            case DOUBLE -> {
                double number = group.getDouble(index, occurrence);
                yield Double.isFinite(number) ? number : Double.toString(number);
            }
            case INT96 -> Int96Timestamp.format(group.getInt96(index, occurrence).getBytes());
            case BINARY, FIXED_LEN_BYTE_ARRAY -> {
                var bytes = group.getBinary(index, occurrence);
                yield isText(type) ? bytes.toStringUsingUTF8() : HexFormat.of().formatHex(bytes.getBytes());
            }
        };
    }

    static boolean isText(Type type) {
        var logical = type.getLogicalTypeAnnotation();
        return logical instanceof LogicalTypeAnnotation.StringLogicalTypeAnnotation
                || logical instanceof LogicalTypeAnnotation.EnumLogicalTypeAnnotation
                || logical instanceof LogicalTypeAnnotation.JsonLogicalTypeAnnotation;
    }

    private Object nested(Group group) {
        var type = group.getType();
        if (type.getLogicalTypeAnnotation() instanceof ListLogicalTypeAnnotation) {
            // Standard three-level LIST wraps each element, including nulls, in a repeated group.
            Type repeated = type.getType(0);
            if (repeated.isPrimitive() || repeated.asGroupType().getFieldCount() != 1
                    || repeated.getName().equals("array") || repeated.getName().equals(type.getName() + "_tuple")) {
                return field(group, 0);
            }
            List<Object> items = new ArrayList<>();
            for (int i = 0; i < group.getFieldRepetitionCount(0); i++) {
                items.add(field(group.getGroup(0, i), 0));
            }
            return items;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        if (type.getLogicalTypeAnnotation() instanceof MapLogicalTypeAnnotation) {
            var entry = type.getType(0).asGroupType();
            if (this == EXPORT && !isText(entry.getType(0))) {
                // JSON object names can only be strings. Keep typed keys as entry records.
                return field(group, 0);
            }
            for (int i = 0; i < group.getFieldRepetitionCount(0); i++) {
                Group pair = group.getGroup(0, i);
                result.put(String.valueOf(field(pair, 0)), entry.getFieldCount() > 1 ? field(pair, 1) : null);
            }
        } else {
            for (int i = 0; i < type.getFieldCount(); i++) {
                result.put(type.getFieldName(i), field(group, i));
            }
        }
        return result;
    }
}
