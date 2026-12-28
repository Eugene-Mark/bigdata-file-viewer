package org.eugene.controller;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.schema.LogicalTypeAnnotation.DecimalLogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.ListLogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.MapLogicalTypeAnnotation;
import org.apache.parquet.schema.Type;
import org.eugene.ui.Constants;

import java.util.ArrayList;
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
            case BINARY, FIXED_LEN_BYTE_ARRAY -> ParquetValues.isText(type) ? "string" : "bytes";
        };
    }

    static List<String> row(Group row) {
        return row(row, Constants.NULL);
    }

    static List<String> row(Group row, String nullValue) {
        int count = row.getType().getFieldCount();
        List<String> cells = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Object value = ParquetValues.DISPLAY.field(row, i);
            if (value == null) cells.add(nullValue);
            else if (value instanceof List || value instanceof Map) cells.add(JSON.toJson(value));
            else cells.add(value.toString());
        }
        return cells;
    }
}
