package org.eugene.ui;

import com.google.gson.*;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** One logical node. Filtering never changes its source path or underlying value. */
record CellValue(String name, String path, JsonElement value) {
    private static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping()
            .setPrettyPrinting().create();
    private static final Pattern IDENTIFIER = Pattern.compile("[a-zA-Z_][a-zA-Z_0-9]*");

    static CellValue parse(String column, String type, String text) {
        if (text == null) return null;
        switch (type) {
            case "ARRAY", "LIST", "MAP", "STRUCT", "RECORD", "UNION" -> {
                try {
                    var parsed = JsonParser.parseString(text);
                    if (parsed.isJsonArray() || parsed.isJsonObject()) {
                        return new CellValue(column, property("", column), parsed);
                    }
                } catch (JsonParseException ignored) {
                    // Some readers supply a display string instead of JSON.
                }
            }
        }
        return null;
    }

    private static String property(String parent, String key) {
        if (!IDENTIFIER.matcher(key).matches()) return parent + "[" + JSON.toJson(key) + "]";
        return parent.isEmpty() ? key : parent + "." + key;
    }

    static String base64(String hex) {
        return Base64.getEncoder().encodeToString(HexFormat.of().parseHex(hex));
    }

    boolean container() {
        return value.isJsonArray() || value.isJsonObject();
    }

    String json() {
        return JSON.toJson(value);
    }

    String copyValue() {
        return value.isJsonPrimitive() ? value.getAsString() : json();
    }

    String summary() {
        if (value.isJsonArray()) return "Array [" + value.getAsJsonArray().size() + "]";
        if (value.isJsonObject()) return "Object {" + value.getAsJsonObject().size() + "}";
        return value.toString();
    }

    boolean matches(String term) {
        return name.toLowerCase(Locale.ROOT).contains(term)
                || (!container() && copyValue().toLowerCase(Locale.ROOT).contains(term));
    }

    List<CellValue> children() {
        var children = new ArrayList<CellValue>();
        if (value.isJsonArray()) {
            for (var element : value.getAsJsonArray()) {
                String index = "[" + children.size() + "]";
                children.add(new CellValue(index, path + index, element));
            }
        } else if (value.isJsonObject()) {
            value.getAsJsonObject().entrySet().forEach(entry -> children.add(
                    new CellValue(entry.getKey(), property(path, entry.getKey()), entry.getValue())));
        }
        return children;
    }
}
