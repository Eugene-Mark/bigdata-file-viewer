package org.eugene.ui;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.junit.Test;

import static org.junit.Assert.*;

public class BinaryPreviewTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void savesExactBytesWithoutOverwritingTheSource() throws Exception {
        var source = temp.newFile("input.parquet").toPath();
        var output = temp.newFile("data.bin").toPath();
        byte[] data = {0, 42, -1, 0};
        BinaryPreview.write(output, source, data);
        assertArrayEquals(data, Files.readAllBytes(output));
        assertThrows(java.io.IOException.class, () -> BinaryPreview.write(source, source, data));
        assertEquals(0, Files.size(source));
    }

    @Test public void readsOnlyBoundedFramesAndPreservesTheOriginalBytes() throws Exception {
        for (String format : new String[]{"png", "jpeg", "gif", "bmp"}) {
            var stream = new ByteArrayOutputStream();
            assertTrue(ImageIO.write(new BufferedImage(1602, 10, BufferedImage.TYPE_INT_RGB), format, stream));
            byte[] data = stream.toByteArray();
            var picture = BinaryPreview.decode(data);
            assertEquals(format, picture.extension());
            assertEquals(1602, picture.width());
            assertTrue(picture.previewWidth() <= 1600);
            assertArrayEquals(stream.toByteArray(), data);
        }
    }

    @Test public void nonImageAndInvalidTextKeepBinaryFallback() throws Exception {
        var bytes = "hello €".getBytes(StandardCharsets.UTF_8);
        assertNull(BinaryPreview.decode(bytes));
        assertEquals("hello €", BinaryPreview.utf8(bytes));
        assertThrows(CharacterCodingException.class, () -> BinaryPreview.utf8(new byte[]{(byte) 255}));
    }
}
