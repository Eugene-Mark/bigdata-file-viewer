package org.eugene.ui;

import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class FolderIndexTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private Path root() throws Exception {
        return temp.getRoot().toPath().toRealPath();
    }

    private void add(String relative) throws Exception {
        Path path = root().resolve(relative);
        Files.createDirectories(path.getParent());
        Files.createFile(path);
    }

    @Test public void scansMixedFormatsAndPrunesUnrelatedDirectories() throws Exception {
        for (String path : List.of("a.ORC", "B.Avro", "year=2025/month=10/x.PARQUET", "_SUCCESS",
                ".cache/private.orc", "other/abc.json", "_temporary/part.parquet", ".x.avro", "~$tmp.orc")) add(path);
        var index = FolderIndex.scan(root());
        assertEquals(0, index.unreadable());
        assertEquals(List.of("year=2025", "a.ORC", "B.Avro"),
                index.root().children().stream().map(FolderIndex.Entry::name).toList());
        assertEquals(root().resolve("year=2025/month=10/x.PARQUET"),
                index.root().children().get(0).children().get(0).children().get(0).path());
    }

    @Test public void searchKeepsAncestorsAndDisambiguatesRepeatedNames() throws Exception {
        add("one/Part-01.parquet");
        add("two/part-01.parquet");
        add("two/other.orc");
        var root = FolderIndex.scan(root()).root();
        var matches = root.matching("part-01");
        assertEquals(2, matches.children().size());
        assertEquals(1, matches.children().get(1).children().size());
        assertNull(root.matching("missing"));
        assertSame(root, root.matching(""));
        assertEquals(2, root.children().get(1).children().size());
    }

    @Test public void datasetUsesAllParquetChildrenAndRejectsMixedData() throws Exception {
        add("orders/a.PARQUET");
        add("orders/nested/b.parquet");
        add("orders/_SUCCESS");
        add("other.orc");
        var tree = FolderIndex.scan(root()).root();
        var files = new java.util.ArrayList<Path>();
        tree.children().get(0).collectParquet(files);
        assertEquals(2, files.size());
        assertThrows(java.io.IOException.class, () -> tree.collectParquet(new java.util.ArrayList<>()));
    }

    @Test public void emptyFolderAndRescan() throws Exception {
        assertTrue(FolderIndex.scan(root()).root().children().isEmpty());
        add("new.parquet");
        assertEquals(1, FolderIndex.scan(root()).root().children().size());
    }

    @Test public void doesNotFollowDirectoryLinks() throws Exception {
        var link = root().resolve("loop");
        try {
            Files.createSymbolicLink(link, root());
        } catch (java.io.IOException | UnsupportedOperationException e) {
            org.junit.Assume.assumeNoException(e);
        }
        try {
            add("data.avro");
            assertEquals(1, FolderIndex.scan(root()).root().children().size());
        } finally {
            Files.delete(link);
        }
    }

    @Test public void cancellationInterruptsScan() throws Exception {
        Path folder = root();
        try {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedIOException.class, () -> FolderIndex.scan(folder));
        } finally {
            Thread.interrupted();
        }
    }
}
