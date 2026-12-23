package org.eugene.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class JsonStylesTest {
    @Test
    public void highlightsEscapedStringsWithoutShiftingSelectionOffsets() {
        String json = "{\n  \"a\\\"b\" : \"x:y 🚀\",\n  \"count\": 42\n}";
        var styles = JsonStyles.highlight(json);
        assertEquals(json.length(), styles.length());
        int offset = 0;
        for (var span : styles) {
            String text = json.substring(offset, offset + span.getLength());
            String expected = switch (text) {
                case "\"a\\\"b\" :", "\"count\":" -> "json-key";
                case "\"x:y 🚀\"" -> "json-string";
                default -> "json-value";
            };
            assertEquals(text, expected, span.getStyle().iterator().next());
            offset += span.getLength();
        }
        assertEquals(7, styles.getSpanCount());
    }
}
