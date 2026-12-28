package org.eugene.ui;

import javafx.css.CssParser;
import org.apache.hadoop.fs.Path;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class ViewerTest {
    @Test
    public void acceptsOnlyPositivePageSizesThatFitInAnInteger() {
        assertEquals(500, Table.parseSize(" 500 "));
        for (String input : new String[]{"", "0", "-1", "1.5", "2147483648", "abc"}) {
            assertEquals(input, 0, Table.parseSize(input));
        }
    }

    @Test
    public void handlesEmptyExactAndPartialPages() {
        assertEquals(new Table.Page(0, 0), Table.Page.at(0, 0, 10));
        assertEquals(1, Table.Page.lastIndex(20, 10));
        assertEquals(new Table.Page(10, 20), Table.Page.at(1, 20, 10));
        assertEquals(new Table.Page(20, 21), Table.Page.at(2, 21, 10));
        assertThrows(IndexOutOfBoundsException.class, () -> Table.Page.at(2, 20, 10));
    }

    @Test
    public void lastPageEndDoesNotOverflow() {
        long count = Long.MAX_VALUE;
        long last = Table.Page.lastIndex(count, 1000);
        assertEquals(count, Table.Page.at(last, count, 1000).to());
    }

    @Test
    public void statusOnlyShowsSizeForLocalFiles() throws IOException {
        var file = Files.createTempFile("viewer sample", ".parquet");
        try {
            Files.write(file, new byte[1250]);
            assertTrue(Dashboard.localSize(new Path(file.toUri())).endsWith("1.3 KB"));
            assertEquals("", Dashboard.localSize(new Path("hdfs://example.org" + file.toUri().getPath())));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    public void viewerStylesParseWithoutErrors() throws IOException {
        var resource = getClass().getResource("/viewer.css");
        assertNotNull(resource);
        var errors = CssParser.errorsProperty();
        int before = errors.size();
        assertFalse(new CssParser().parse(resource).getRules().isEmpty());
        assertEquals(errors.toString(), before, errors.size());
    }
}
