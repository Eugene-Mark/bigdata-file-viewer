package org.eugene.ui;

import java.util.BitSet;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class GridCopyTest {
    @Test public void quotesSpreadsheetFieldsAndPreservesEmptyCells() {
        String[] data = {"hidden", "a\tb", "x\ny", "a\"b", "", null, "z\r", ""};
        var columns = new BitSet();
        columns.set(1, data.length);
        assertEquals("\"a\tb\"\t\"x\ny\"\t\"a\"\"b\"\t\tNULL\t\"z\r\"\t",
                GridCopy.line(columns, i -> data[i], true));
    }

    @Test public void singleCellCopiesVerbatim() {
        var columns = new BitSet();
        columns.set(3);
        String json = "[{\"a\":1}]\n";
        assertEquals(json, GridCopy.line(columns, i -> json, false));
    }
}
