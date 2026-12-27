package org.eugene.util;

import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.schema.MessageTypeParser;
import org.eugene.controller.ParquetPages;
import org.eugene.controller.ViewerRows;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import java.util.List;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

/** Run explicitly with mvn -Dtest=ExcelRolloverIT -DargLine=-Xmx1g test. */
public class ExcelRolloverIT {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void splitsAtRealExcelLimitAndRepeatsHeader() throws Exception {
        var path = new org.apache.hadoop.fs.Path(folder.getRoot().toURI().resolve("input.parquet"));
        var schema = MessageTypeParser.parseMessageType("message orders { required int32 id; }");
        var factory = new SimpleGroupFactory(schema);
        try (var writer = ExampleParquetWriter.builder(path).withType(schema).build()) {
            for (int i = 1; i <= 1_048_576; i++) writer.write(factory.newGroup().append("id", i));
        }
        var source = ViewerRows.paged(new ParquetPages(path));
        var output = folder.getRoot().toPath().resolve("output.xlsx");
        var columns = List.of("id");
        var options = new RowExporter.Options(RowExporter.Format.XLSX, 0, source.size(), columns, ",", true, false);
        RowExporter.write(output, source, columns, options, n -> {});
        // Read the worksheet XML as a stream so verification also fits into the heap.
        try (var file = new ZipFile(output.toFile())) {
            verifySheet(file, 1, 1, 1_048_575);
            verifySheet(file, 2, 1_048_576, 1);
            assertNull(file.getEntry("xl/worksheets/sheet3.xml"));
        }
    }

    private static void verifySheet(ZipFile file, int sheet, int first, int count) throws Exception {
        var entry = file.getEntry("xl/worksheets/sheet" + sheet + ".xml");
        try (var in = file.getInputStream(entry)) {
            var xml = XMLInputFactory.newDefaultFactory().createXMLStreamReader(in);
            int rows = 0;
            String header = null, filter = null, dimension = null, state = null;
            while (xml.hasNext()) {
                if (xml.next() != XMLStreamConstants.START_ELEMENT) continue;
                switch (xml.getLocalName()) {
                    case "dimension" -> dimension = xml.getAttributeValue(null, "ref");
                    case "autoFilter" -> filter = xml.getAttributeValue(null, "ref");
                    case "pane" -> state = xml.getAttributeValue(null, "state");
                    case "t" -> header = xml.getElementText();
                    case "v" -> assertEquals(first + rows++, Double.parseDouble(xml.getElementText()), 0.0);
                }
            }
            xml.close();
            assertEquals("id", header);
            assertEquals(count, rows);
            assertEquals("A1:A" + (count + 1), dimension);
            assertEquals(dimension, filter);
            assertEquals("frozen", state);
        }
    }
}
