package org.eugene;

import org.apache.avro.generic.GenericRecord;
import org.apache.hadoop.fs.Path;
import org.eugene.controller.AVRODataParser;
import org.eugene.controller.ORCDataParser;
import org.eugene.core.avro.AVROReader;
import org.eugene.core.orc.ORCReader;
import org.eugene.model.CommonData;
import org.eugene.model.TableMeta;
import org.eugene.persistent.VirtualDB;
import org.junit.Test;

import java.net.URL;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Opens the Avro and ORC samples that sit beside the Parquet fixture
 * through the existing parsers and readers.
 */
public class AvroOrcSampleTest {
    private static final int EXPECTED_ROWS = 24000;
    private static final int EXPECTED_COLUMNS = 22;

    @Test
    public void testAvroSampleOpens() throws Exception {
        Path path = resourcePath("000000_0.avro");

        List<GenericRecord> records = new AVROReader().read(path);
        assertNotNull("AVROReader returned null", records);
        assertEquals(EXPECTED_ROWS, records.size());

        AVRODataParser parser = new AVRODataParser();
        assertTrue(parser.parseData(path));
        assertLoaded("000000_0", "AAAAAAAABAAAAAAA");
    }

    @Test
    public void testOrcSampleOpens() throws Exception {
        Path path = resourcePath("000000_0.orc");

        ORCReader reader = new ORCReader();
        assertTrue("ORCReader failed to open the sample", reader.read(path));
        assertLoaded("000000_0", "AAAAAAAABAAAAAAA");

        ORCDataParser parser = new ORCDataParser();
        assertTrue(parser.parseData(path));
        assertLoaded("000000_0", "AAAAAAAABAAAAAAA");
    }

    private static Path resourcePath(String name) throws Exception {
        URL url = AvroOrcSampleTest.class.getClassLoader().getResource(name);
        assertNotNull(url);
        return new Path(url.toURI());
    }

    private static void assertLoaded(String expectedName, String expectedItemId) {
        TableMeta meta = VirtualDB.getInstance().getTableMeta();
        CommonData data = VirtualDB.getInstance().getCommonData();
        assertNotNull(meta);
        assertNotNull(data);
        assertEquals(EXPECTED_ROWS, meta.getRow());
        assertEquals(EXPECTED_COLUMNS, meta.getColumn());
        assertEquals(EXPECTED_COLUMNS, data.getColumnToType().size());
        assertEquals(expectedName, data.getName());
        assertEquals(EXPECTED_ROWS, data.getData().size());
        assertEquals(expectedItemId, data.getData().get(0).get(1));
    }
}
