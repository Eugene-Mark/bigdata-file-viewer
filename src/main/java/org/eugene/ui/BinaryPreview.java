package org.eugene.ui;

import org.eugene.controller.ViewerRows;
import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

final class BinaryPreview {
    private BinaryPreview() {}

    record Picture(String extension, int width, int height, int previewWidth, int previewHeight, int[] pixels) {}

    static String utf8(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    // Read a single, bounded frame off the FX thread. Export always uses the original bytes.
    static Picture decode(byte[] bytes) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String extension = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!java.util.Set.of("jpeg", "png", "gif", "bmp").contains(extension)) return null;
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || (long) w * h > 40_000_000 || Math.max(w, h) > 32768) return null;
                var params = reader.getDefaultReadParam();
                int step = (Math.max(w, h) + 1599) / 1600;
                params.setSourceSubsampling(step, step, 0, 0);
                var image = reader.read(0, params);
                int pw = image.getWidth(), ph = image.getHeight();
                return new Picture(extension, w, h, pw, ph, image.getRGB(0, 0, pw, ph, null, 0, pw));
            } finally {
                reader.dispose();
            }
        }
    }

    static VBox view(String hex, ViewerRows source) {
        byte[] bytes = HexFormat.of().parseHex(hex);
        var text = new TextArea();
        text.setEditable(false);
        text.setWrapText(true);
        text.setAccessibleText("Binary value");
        var image = new ImageView();
        image.setPreserveRatio(true);
        var body = new StackPane(text, image);
        body.setMinSize(0, 0);
        VBox.setVgrow(body, Priority.ALWAYS);
        image.fitWidthProperty().bind(body.widthProperty());
        image.fitHeightProperty().bind(body.heightProperty());
        var save = new Button("Save Binary…");
        var copy = ExplorerSupport.action("Copy value", ViewerIcon.COPY, () -> ExplorerSupport.copy(text.getText()));
        var picture = new ToggleButton("Image");
        var raw = new ToggleButton("Hex");
        var base = new ToggleButton("Base64");
        var utf = new ToggleButton("UTF-8");
        var modes = new ToggleGroup();
        modes.getToggles().addAll(raw, base, utf, picture);
        picture.setVisible(false);
        picture.managedProperty().bind(picture.visibleProperty());
        image.visibleProperty().bind(picture.selectedProperty());
        text.visibleProperty().bind(picture.selectedProperty().not());

        modes.selectedToggleProperty().addListener((obs, old, current) -> {
            if (current == null) { modes.selectToggle(old); return; }
            copy.setDisable(current == picture);
            if (current == picture) return;
            text.getStyleClass().removeAll("schema", "cell-text", "cell-hint");
            try {
                String content = current == raw ? hex : current == base ? Base64.getEncoder().encodeToString(bytes) : utf8(bytes);
                text.getStyleClass().add(current == utf ? "cell-text" : "schema");
                text.setText(content.length() > 65536 ? content.substring(0, 65536) + "… (preview)" : content);
                copy.setOnAction(e -> ExplorerSupport.copy(content));
            } catch (CharacterCodingException invalid) {
                text.getStyleClass().add("cell-hint");
                text.setText("Not valid UTF-8. Use Hex or Base64 to inspect the bytes.");
                copy.setDisable(true);
            }
        });
        raw.setSelected(true);
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var bar = new HBox(4, picture, raw, base, utf, spacer, copy, save);
        bar.getStyleClass().add("schema-controls");
        var preview = new VBox(6, bar, body);
        save.setOnAction(e -> save(save, bytes, "bin", source));
        var task = new Task<Picture>() {
            @Override protected Picture call() throws IOException { return decode(bytes); }
        };
        task.setOnSucceeded(e -> {
            var result = task.getValue();
            if (result == null) return;
            var frame = new WritableImage(result.previewWidth(), result.previewHeight());
            frame.getPixelWriter().setPixels(0, 0, result.previewWidth(), result.previewHeight(),
                    PixelFormat.getIntArgbInstance(), result.pixels(), 0, result.previewWidth());
            image.setImage(frame);
            picture.setTooltip(new Tooltip(result.extension().toUpperCase(Locale.ROOT)
                    + "  ·  " + result.width() + " × " + result.height()));
            picture.setVisible(true);
            if (raw.isSelected()) picture.setSelected(true);
            save.setText("Save Image…");
            save.setOnAction(event -> save(save, bytes, result.extension(), source));
        });
        preview.sceneProperty().addListener((obs, before, after) -> {
            if (before != null && after == null) task.cancel();
        });
        var thread = new Thread(task, "cell-image");
        thread.setDaemon(true);
        thread.start();
        return preview;
    }

    private static void save(Button button, byte[] bytes, String extension, ViewerRows source) {
        var chooser = new FileChooser();
        chooser.setTitle("Save Original Bytes");
        chooser.setInitialFileName("cell." + extension);
        var file = chooser.showSaveDialog(button.getScene().getWindow());
        if (file == null) return;
        button.setDisable(true);
        var task = new Task<Void>() {
            @Override protected Void call() throws IOException {
                if (source.isInput(file.toPath())) throw new IOException("Choose a destination outside the source files.");
                write(file.toPath(), source.localFile(), bytes);
                return null;
            }
        };
        task.setOnSucceeded(e -> button.setDisable(false));
        task.setOnFailed(e -> {
            button.setDisable(false);
            Notifier.error("Could not save the cell. " + task.getException().getMessage());
        });
        new Thread(task, "save-cell").start();
    }

    static void write(Path target, Path source, byte[] bytes) throws IOException {
        if (Files.exists(target) && Files.isSameFile(target, source)) {
            throw new IOException("Choose a different file to avoid overwriting the open Parquet file.");
        }
        var temp = Files.createTempFile(target.toAbsolutePath().getParent(), ".cell-", ".tmp");
        try {
            Files.write(temp, bytes);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
