package org.eugene.ui;

import org.junit.Test;

import static org.junit.Assert.*;

public class CellValueTest {
    @Test
    public void preservesOriginalArrayIndicesAndMapKeys() {
        var root = CellValue.parse("items", "ARRAY", """
                [null, {"options":{"color":"Mint","a.b":1234567890123456789}}]
                """);
        var options = root.children().get(1).children().get(0);
        var color = options.children().get(0);
        assertEquals("items[1].options.color", color.path());
        assertTrue(color.matches("col"));
        assertTrue(color.matches("mint"));
        assertEquals("Mint", color.copyValue());
        assertEquals("items[1].options[\"a.b\"]", options.children().get(1).path());
        assertTrue(root.json().contains("1234567890123456789"));
    }

    @Test
    public void preservesNullAndEmptyContainers() {
        var values = CellValue.parse("x", "LIST", "[null,\"null\",[],{}]").children();
        assertEquals("null", values.get(0).summary());
        assertEquals("\"null\"", values.get(1).summary());
        assertEquals("[]", values.get(2).json());
        assertEquals("{}", values.get(3).json());
    }

    @Test
    public void leavesScalarsAndUnparseableValuesAsText() {
        assertNull(CellValue.parse("notes", "STRING", "[draft]"));
        assertNull(CellValue.parse("items", "ARRAY", null));
        assertNull(CellValue.parse("address", "STRUCT", "{"));
    }

    @Test public void onlyPromotesBoundedJsonDocumentsFromText() {
        var json = CellValue.parse("payload", "STRING", "  {\"items\":[1,null]} ");
        assertEquals("payload.items[1]", json.children().get(0).children().get(1).path());
        assertEquals(2, CellValue.parse("x", "STRING", "[1,2]").children().size());
        for (String invalid : new String[]{"null", "42", "{unquoted:true}", "[1] trailing",
                "[] []", "[1,]", "[".repeat(65) + "]".repeat(65)}) {
            assertNull(invalid, CellValue.parse("x", "STRING", invalid));
        }
    }
}
