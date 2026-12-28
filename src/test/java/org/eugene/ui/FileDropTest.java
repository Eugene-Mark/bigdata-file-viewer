package org.eugene.ui;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

import static org.junit.Assert.*;

public class FileDropTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void acceptsSupportedInputsIncludingExtensionlessParquet() throws Exception {
        for (String name : List.of("日本 orders.PARQUET", "data.orc", "a.Avro", "part-0001")) {
            assertNull(FileDrop.validate(List.of(folder.newFile(name))));
        }
    }

    @Test public void rejectsInvalidDropsBeforeOpening() throws Exception {
        var file = folder.newFile("data.parquet");
        assertNotNull(FileDrop.validate(List.of(file, file)));
        assertNotNull(FileDrop.validate(List.of(folder.getRoot())));
        assertNotNull(FileDrop.validate(List.of(new File(folder.getRoot(), "missing.orc"))));
        assertNotNull(FileDrop.validate(List.of(folder.newFile("other.txt"))));
    }
}
