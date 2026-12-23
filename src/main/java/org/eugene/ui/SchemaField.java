package org.eugene.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Keep the grid column separately because field names may themselves contain dots. */
record SchemaField(String name, String path, String column, String type, List<SchemaField> children) {
    static List<SchemaField> fields(JsonElement schema) {
        return describe("", "", null, schema).children();
    }

    private static SchemaField describe(String name, String path, String column, JsonElement schema) {
        List<SchemaField> children = new ArrayList<>();
        String type = readType(schema, path, column, children);
        return new SchemaField(name, path, column, type, List.copyOf(children));
    }

    private static void add(List<SchemaField> children, String parent, String column, String name, JsonElement value) {
        children.add(describe(name, parent.isEmpty() ? name : parent + "." + name,
                column == null ? name : column, value));
    }

    private static String readType(JsonElement value, String path, String column, List<SchemaField> children) {
        if (value == null || value.isJsonNull()) return "null";
        if (value.isJsonPrimitive()) return value.getAsString();
        if (value.isJsonArray()) {
            // Avro unions can contain a nullable record or multiple distinct named types.
            List<JsonElement> branches = new ArrayList<>();
            for (var branch : value.getAsJsonArray()) {
                if (!branch.isJsonPrimitive() || !"null".equals(branch.getAsString())) branches.add(branch);
            }
            if (branches.size() == 1) return readType(branches.get(0), path, column, children) + "?";
            for (var branch : branches) {
                String label = branch.isJsonObject() && branch.getAsJsonObject().has("name")
                        ? branch.getAsJsonObject().get("name").getAsString() : "[" + children.size() + "]";
                add(children, path, column, label, branch);
            }
            return branches.isEmpty() ? "null" : "union";
        }

        JsonObject object = value.getAsJsonObject();
        boolean orc = object.has("category");
        String type = readType(object.get(orc ? "category" : "type"), path, column, children);
        if (object.has("fields")) {
            for (var entry : object.getAsJsonArray("fields")) {
                JsonObject field = entry.getAsJsonObject();
                if (orc) {
                    for (var pair : field.entrySet()) add(children, path, column, pair.getKey(), pair.getValue());
                } else {
                    add(children, path, column, field.get("name").getAsString(), field);
                }
            }
        }
        if ("array".equals(type) && object.has("items")) add(children, path, column, "element", object.get("items"));
        if ("map".equals(type) && object.has("values")) add(children, path, column, "value", object.get("values"));
        if (orc && object.has("children")) {
            for (var child : object.getAsJsonArray("children")) {
                String label = switch (type) {
                    case "map" -> children.isEmpty() ? "key" : "value";
                    case "array", "list" -> "element";
                    default -> "[" + children.size() + "]";
                };
                add(children, path, column, label, child);
            }
        }
        if (object.has("logicalType")) type = object.get("logicalType").getAsString();
        if (object.has("repetition")) {
            type += switch (object.get("repetition").getAsString()) {
                case "OPTIONAL" -> "?";
                case "REPEATED" -> "[]";
                default -> "";
            };
        }
        return type;
    }

    static List<SchemaField> filter(List<SchemaField> fields, String query) {
        String term = query.strip().toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return fields;
        List<SchemaField> matches = new ArrayList<>();
        for (SchemaField field : fields) {
            if (field.path.toLowerCase(Locale.ROOT).contains(term)) {
                matches.add(field);
            } else {
                var nested = filter(field.children, term);
                if (!nested.isEmpty()) matches.add(new SchemaField(field.name, field.path, field.column, field.type, nested));
            }
        }
        return matches;
    }
}
