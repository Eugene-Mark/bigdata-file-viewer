package org.eugene.ui;

import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

final class JsonStyles {
    private static final Pattern STRING = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*+\"(\\s*:)?");

    private JsonStyles() {}

    static StyleSpans<Collection<String>> highlight(String json) {
        var spans = new StyleSpansBuilder<Collection<String>>();
        var matcher = STRING.matcher(json);
        int start = 0;
        while (matcher.find()) {
            spans.add(List.of("json-value"), matcher.start() - start);
            String style = matcher.group(1) == null ? "json-string" : "json-key";
            spans.add(List.of(style), matcher.end() - matcher.start());
            start = matcher.end();
        }
        spans.add(List.of("json-value"), json.length() - start);
        return spans.create();
    }
}
