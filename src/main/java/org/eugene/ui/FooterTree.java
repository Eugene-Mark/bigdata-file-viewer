package org.eugene.ui;

import javafx.scene.control.TreeItem;
import org.apache.parquet.format.*;
import shaded.parquet.org.apache.thrift.TBase;
import shaded.parquet.org.apache.thrift.TFieldIdEnum;
import shaded.parquet.org.apache.thrift.meta_data.FieldMetaData;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** Keep optional fields, list order and duplicate metadata keys from the serialized footer. */
final class FooterTree {
    record Entry(String name, String value) {}

    static TreeItem<Entry> leaf(String name, String value) {
        return new TreeItem<>(new Entry(name, value));
    }

    static TreeItem<Entry> branch(String name, String value, Supplier<List<TreeItem<Entry>>> children) {
        var item = leaf(name, value);
        var placeholder = leaf("", "");
        item.getChildren().add(placeholder);
        item.addEventHandler(TreeItem.<Entry>branchExpandedEvent(), event -> {
            if (event.getTreeItem() == item && item.getChildren().contains(placeholder)) {
                var entries = children.get();
                item.getChildren().setAll(entries);
            }
        });
        return item;
    }

    static List<TreeItem<Entry>> fields(TBase<?, ?> struct, int leafColumns) {
        return fields(struct, leafColumns, null);
    }

    // Thrift registers field enums by the concrete class, not by the TBase interface.
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List<TreeItem<Entry>> fields(TBase struct, int leafColumns, Type physical) {
        List<TreeItem<Entry>> result = new ArrayList<>();
        for (Object key : FieldMetaData.getStructMetaDataMap(struct.getClass()).keySet()) {
            var field = (TFieldIdEnum) key;
            if (!struct.isSet(field)) continue;
            Object value = struct.getFieldValue(field);
            String id = field.getFieldName();
            String name = title(id);
            if (value instanceof List<?> list) {
                if (list.isEmpty() && (id.equals("key_value_metadata") || id.equals("column_orders"))) continue;
                String count = switch (id) {
                    case "schema" -> leafColumns + (leafColumns == 1 ? " leaf column" : " leaf columns");
                    case "key_value_metadata" -> list.size() + (list.size() == 1 ? " entry" : " entries");
                    default -> Integer.toString(list.size());
                };
                if (list.isEmpty()) result.add(leaf(name, count));
                else result.add(branch(name, count, () -> range(list, 0, list.size())));
            } else if (value instanceof TBase<?, ?> child) {
                if (FieldMetaData.getStructMetaDataMap(child.getClass()).isEmpty()) {
                    result.add(leaf(name, "Present"));
                    continue;
                }
                Type type = struct instanceof ColumnMetaData column ? column.type : physical;
                result.add(branch(name, "", () -> fields(child, 0, type)));
            } else if (value instanceof byte[] bytes) {
                result.add(leaf(name, binary(bytes, struct instanceof Statistics ? physical : null)));
            } else {
                result.add(leaf(name, String.valueOf(value)));
            }
        }
        return result;
    }

    // Limit fan-out even for files with thousands of row groups or columns.
    private static List<TreeItem<Entry>> range(List<?> list, int from, int to) {
        List<TreeItem<Entry>> items = new ArrayList<>();
        if (to - from > 100) {
            int step = Math.max(100, (to - from + 99) / 100);
            for (int i = from; i < to; i += step) {
                int start = i, end = Math.min(i + step, to);
                items.add(branch((i + 1) + "–" + end, "", () -> range(list, start, end)));
            }
            return items;
        }
        for (int i = from; i < to; i++) {
            Object value = list.get(i);
            String index = Integer.toString(i + 1);
            if (value instanceof KeyValue pair) {
                items.add(leaf(pair.key, pair.isSetValue() ? pair.value : "(unset)"));
            } else if (value instanceof TBase<?, ?> child) {
                String name = title(child.getClass().getSimpleName()) + " " + index;
                String detail = "";
                if (child instanceof RowGroup group) {
                    name = "Row Group " + index;
                    detail = String.format(Locale.US, "%,d rows", group.num_rows);
                } else if (child instanceof SchemaElement element) {
                    name = element.name;
                    detail = element.isSetType() ? element.type.name() : "Group";
                } else if (child instanceof ColumnChunk chunk && chunk.isSetMeta_data()) {
                    name = String.join(".", chunk.meta_data.path_in_schema);
                    detail = chunk.meta_data.type.name();
                } else if (child instanceof ColumnOrder order) {
                    name = "Column " + index;
                    if (order.getSetField() != null) detail = order.getSetField().getFieldName();
                }
                items.add(branch(name, detail, () -> fields(child, 0)));
            } else items.add(leaf(index, String.valueOf(value)));
        }
        return items;
    }

    private static String binary(byte[] bytes, Type physical) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (physical == Type.INT64 && bytes.length == 8) return Long.toString(buffer.getLong());
        if (physical == Type.INT32 && bytes.length == 4) return Integer.toString(buffer.getInt());
        if (physical == Type.DOUBLE && bytes.length == 8) return Double.toString(buffer.getDouble());
        if (physical == Type.FLOAT && bytes.length == 4) return Float.toString(buffer.getFloat());
        return "0x" + HexFormat.of().formatHex(bytes);
    }

    private static String title(String id) {
        if (id.equals("key_value_metadata")) return "Key-Value Metadata";
        if (id.equals("meta_data")) return "Metadata";
        var result = new StringBuilder();
        for (String word : id.split("_")) {
            if (result.length() > 0) result.append(' ');
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }
}
