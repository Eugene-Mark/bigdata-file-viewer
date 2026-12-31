package org.eugene.core.common;

import org.apache.hadoop.fs.Path;
import org.eugene.controller.ParquetDataParser;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class HdfsIT {
    @Test public void openParquetFromHdfs() throws Exception {
        var path = new Path("hdfs://127.0.0.1:19000/orders-nested.parquet");
        var rows = new ArrayList<List<String>>();
        var result = ParquetDataParser.readRows(path, rows::add);

        assertEquals(7, result.schema().getFieldCount());
        assertEquals(24, rows.size());
        assertEquals("71001", rows.get(0).get(0));
    }
}
