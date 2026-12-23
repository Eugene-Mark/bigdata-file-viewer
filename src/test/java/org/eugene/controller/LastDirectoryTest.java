package org.eugene.controller;

import org.apache.hadoop.fs.Path;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import static org.junit.Assert.*;

public class LastDirectoryTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();
    private final Preferences prefs = Preferences.userRoot().node("bdf-test-" + UUID.randomUUID());

    @After
    public void cleanup() throws BackingStoreException {
        prefs.removeNode();
    }

    private static class TestRenderer extends Renderer {
        File initial;
        File selection;
        boolean success = true;

        TestRenderer(Preferences prefs) {
            super(null, prefs);
        }

        @Override File chooseLocalFile(File directory) {
            initial = directory;
            return selection;
        }

        @Override public boolean loadAndShow(Path path) {
            return success;
        }
    }

    private File openFirstFile() throws IOException {
        File directory = files.newFolder("data files");
        TestRenderer renderer = new TestRenderer(prefs);
        renderer.selection = new File(directory, "first.parquet");
        assertTrue(renderer.loadAndShow());
        assertNull(renderer.initial);
        return directory;
    }

    @Test
    public void restoresParentInNewViewer() throws Exception {
        File directory = openFirstFile();
        TestRenderer next = new TestRenderer(prefs);
        assertFalse(next.loadAndShow());
        assertEquals(directory, next.initial);
    }

    @Test
    public void cancellationAndFailurePreservePreviousDirectory() throws IOException {
        File directory = openFirstFile();
        TestRenderer next = new TestRenderer(prefs);
        assertFalse(next.loadAndShow());
        next.selection = files.newFile("broken.parquet");
        next.success = false;
        assertFalse(next.loadAndShow());
        assertEquals(directory, next.initial);
        next.selection = null;
        assertFalse(next.loadAndShow());
        assertEquals(directory, next.initial);
    }

    @Test
    public void missingDirectoryFallsBackToChooserDefault() throws IOException {
        assertTrue(openFirstFile().delete());
        TestRenderer next = new TestRenderer(prefs);
        assertFalse(next.loadAndShow());
        assertNull(next.initial);
    }

    @Test
    public void laterSuccessReplacesDirectory() throws IOException {
        openFirstFile();
        TestRenderer next = new TestRenderer(prefs);
        next.selection = files.newFile("second.parquet");
        assertTrue(next.loadAndShow());
        next.selection = null;
        assertFalse(next.loadAndShow());
        assertEquals(files.getRoot().getAbsoluteFile(), next.initial);
    }
}
