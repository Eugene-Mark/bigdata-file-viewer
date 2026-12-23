package org.eugene.controller;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.DecimalLogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.ListLogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.MapLogicalTypeAnnotation;
import org.apache.parquet.schema.Type;
import org.eugene.ui.Constants;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.apache.parquet.schema.Type.Repetition.REPEATED;

/** Adapt Parquet values to the table and the dashboard's JSON schema view. */
final class ParquetDisplay {
    private static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    private ParquetDisplay() {}

    static String schemaJson(Type schema) {
        return JSON.toJson(describe(schema));
    }

    private static Map<String, Object> describe(Type type) {
        Map<String, Object> description = new LinkedHashMap<>();
        description.put("name", type.getName());
        description.put("repetition", type.getRepetition().name());
        if (type.getLogicalTypeAnnotation() != null) {
            description.put("logicalType", type.getLogicalTypeAnnotation().toString());
        }
        if (type.isPrimitive()) {
            description.put("type", type.asPrimitiveType().getPrimitiveTypeName().name());
        } else {
            description.put("type", "group");
            description.put("fields", type.asGroupType().getFields().stream().map(ParquetDisplay::describe).toList());
        }
        return description;
    }

    static String columnType(Type type) {
        if (type.isRepetition(REPEATED)) return "array";
        if (type.getLogicalTypeAnnotation() instanceof ListLogicalTypeAnnotation) return "array";
        if (type.getLogicalTypeAnnotation() instanceof MapLogicalTypeAnnotation) return "map";
        if (!type.isPrimitive()) return "record";
        if (type.getLogicalTypeAnnotation() instanceof DecimalLogicalTypeAnnotation) return "decimal";
        return switch (type.asPrimitiveType().getPrimitiveTypeName()) {
            case INT32 -> "int";
            case INT64 -> "long";
            case FLOAT -> "float";
            case DOUBLE -> "double";
            case BOOLEAN -> "boolean";
            case INT96 -> "timestamp";
            case BINARY, FIXED_LEN_BYTE_ARRAY -> isText(type) ? "string" : "bytes";
        };
    }

    static List<String> row(Group row) {
        int count = row.getType().getFieldCount();
        List<String> cells = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Object value = field(row, i);
            if (value == null) cells.add(Constants.NULL);
            else if (value instanceof List || value instanceof Map) cells.add(JSON.toJson(value));
            else cells.add(value.toString());
        }
        return cells;
    }

    private static Object field(Group group, int index) {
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

    private static Object value(Group group, int index, int occurrence, Type type) {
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

    private static boolean isText(Type type) {
        var logical = type.getLogicalTypeAnnotation();
        return logical instanceof LogicalTypeAnnotation.StringLogicalTypeAnnotation
                || logical instanceof LogicalTypeAnnotation.EnumLogicalTypeAnnotation
                || logical instanceof LogicalTypeAnnotation.JsonLogicalTypeAnnotation;
    }

    private static Object nested(Group group) {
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
            for (int i = 0; i < group.getFieldRepetitionCount(0); i++) {
                Group pair = group.getGroup(0, i);
                result.put(String.valueOf(field(pair, 0)), field(pair, 1));
            }
        } else {
            for (int i = 0; i < type.getFieldCount(); i++) {
                result.put(type.getFieldName(i), field(group, i));
            }
        }
        return result;
    }
}
