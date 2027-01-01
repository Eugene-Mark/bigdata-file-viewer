package org.eugene.ui;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import java.util.ArrayList;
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
            case "STRING", "VARCHAR", "CHAR", "UNION", "PRIMITIVE" -> {
                if (!structured(text)) return null;
            }
            case "ARRAY", "LIST", "MAP", "STRUCT", "RECORD" -> { }
            default -> { return null; }
        }
        try {
            var parsed = JsonParser.parseString(text);
            if (parsed.isJsonArray() || parsed.isJsonObject()) {
                return new CellValue(column, property("", column), parsed);
            }
        } catch (JsonParseException ignored) {
            // Some readers supply a display string instead of JSON.
        }
        return null;
    }

    private static String property(String parent, String key) {
        if (!IDENTIFIER.matcher(key).matches()) return parent + "[" + JSON.toJson(key) + "]";
        return parent.isEmpty() ? key : parent + "." + key;
    }

    // Gson's convenience parser is lenient. Validate before treating ordinary text as JSON.
    private static boolean structured(String text) {
        if (text.length() > 1_048_576) return false;
        String start = text.stripLeading();
        if (!start.startsWith("{") && !start.startsWith("[")) return false;
        try (var reader = new JsonReader(new StringReader(text))) {
            int depth = 0;
            for (int tokens = 0; tokens < 20_000; tokens++) {
                switch (reader.peek()) {
                    case BEGIN_ARRAY -> { reader.beginArray(); depth++; }
                    case BEGIN_OBJECT -> { reader.beginObject(); depth++; }
                    case END_ARRAY -> { reader.endArray(); depth--; }
                    case END_OBJECT -> { reader.endObject(); depth--; }
                    case NAME -> reader.nextName();
                    case STRING, NUMBER -> reader.nextString();
                    case BOOLEAN -> reader.nextBoolean();
                    case NULL -> reader.nextNull();
                    case END_DOCUMENT -> { return depth == 0; }
                }
                if (depth > 64) return false;
            }
        } catch (IOException | IllegalStateException invalid) {
            return false;
        }
        return false;
    }

    static String size(String raw) {
        return String.format(Locale.US, "%,d characters  ·  %,d UTF-8 bytes",
                raw.codePointCount(0, raw.length()), raw.getBytes(StandardCharsets.UTF_8).length);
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
