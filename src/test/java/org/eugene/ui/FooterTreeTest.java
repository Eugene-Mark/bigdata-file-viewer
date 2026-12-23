package org.eugene.ui;

import javafx.scene.control.TreeItem;
import org.apache.parquet.format.FileMetaData;
import org.apache.parquet.format.KeyValue;
import org.apache.parquet.format.RowGroup;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class FooterTreeTest {
    @Test
    public void hidesAbsentFieldsAndPreservesDuplicateKeysAndValues() {
        var file = new FileMetaData(2, List.of(), 0, List.of());
        file.setKey_value_metadata(new ArrayList<>());
        var base = FooterTree.fields(file, 0);
        assertEquals(List.of("Version", "Schema", "Num Rows", "Row Groups"),
                base.stream().map(item -> item.getValue().name()).toList());
        assertEquals("2", base.get(0).getValue().value());
        file.addToKey_value_metadata(new KeyValue("batch").setValue("one\ntwo"));
        file.addToKey_value_metadata(new KeyValue("batch").setValue("three"));
        var metadata = FooterTree.fields(file, 0).get(4);
        assertEquals("Key-Value Metadata", metadata.getValue().name());
        assertFalse(metadata.isExpanded());
        metadata.setExpanded(true);
        assertEquals("one\ntwo", metadata.getChildren().get(0).getValue().value());
        assertEquals("three", metadata.getChildren().get(1).getValue().value());
    }

    @Test
    public void lazyRangesKeepAllRowGroupsReachable() {
        var file = new FileMetaData(1, List.of(), 0, new ArrayList<>());
        for (int i = 0; i < 10001; i++) file.addToRow_groups(new RowGroup(List.of(), 0, 0));
        TreeItem<FooterTree.Entry> item = FooterTree.fields(file, 0).get(3);
        while (!item.getValue().name().equals("Row Group 10001")) {
            assertFalse(item.isExpanded());
            item.setExpanded(true);
            var children = item.getChildren();
            assertTrue(children.size() <= 100);
            item = children.get(children.size() - 1);
        }
        assertEquals("0 rows", item.getValue().value());
    }
}
