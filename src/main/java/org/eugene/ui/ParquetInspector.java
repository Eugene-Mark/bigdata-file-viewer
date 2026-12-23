package org.eugene.ui;

import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import org.eugene.model.ParquetLayout;

import java.util.Locale;

/** Schematic layout in file order. Row positions are one-based, like the grid. */
final class ParquetInspector extends ScrollPane {
    private final VBox layout = new VBox(7);

    private ParquetLayout current;

    ParquetInspector() {
        getStyleClass().add("inspector");
        layout.getStyleClass().add("file-layout");
        setContent(layout);
        setFitToWidth(true);
        setMinSize(0, 0);
        setVisible(false);
        sceneProperty().addListener((observable, old, scene) -> {
            if (scene != null && layout.getChildren().isEmpty() && current != null) render(current);
        });
    }

    void load(ParquetLayout file) {
        current = file;
        layout.getChildren().clear();
        setVvalue(0);
        setVisible(file != null);
        if (file != null && getScene() != null && layout.getChildren().isEmpty()) render(file);
    }

    private void render(ParquetLayout file) {
        label("layout-summary", format("%,d rows  ·  %,d row group%s", file.rows(),
                file.groupCount(), file.groupCount() == 1 ? "" : "s"));
        label("file-marker", file.magic() + "    File header");
        int previous = 0;
        for (var group : file.preview()) {
            int skipped = group.number() - previous - 1;
            if (skipped > 0) label("layout-summary", format("⋯    %,d row groups omitted", skipped));
            var title = new Label(format("Row group %,d", group.number()));
            title.getStyleClass().add("group-title");
            String range = group.rows() == 0 ? "Empty" :
                    format("Rows %,d–%,d", group.firstRow(), group.firstRow() + group.rows() - 1);
            var size = new Label(sizeOf(group.compressedBytes()) + " on disk");
            size.setTooltip(new Tooltip(format("%,d bytes in column chunks", group.compressedBytes())));
            size.getStyleClass().add("layout-summary");
            VBox block = new VBox(3, title, new Label(range), size);
            block.getStyleClass().add("row-group");
            layout.getChildren().add(block);
            previous = group.number();
        }
        label("file-marker", "Footer");
        label("footer-info", format("%,d leaf columns  ·  %,d metadata entries",
                file.columns(), file.metadataEntries()));
        label("footer-info", "Compression: " + (file.codecs().isBlank() ? "Unknown" : file.codecs()));
        String writer = file.writer();
        if (writer == null || writer.isBlank()) writer = "Unknown";
        int build = writer.indexOf(" (build ");
        Label source = label("footer-info", "Writer: " + (build > 0 ? writer.substring(0, build) : writer));
        source.setTooltip(new Tooltip(writer));
        label("file-marker", "Footer length field    ·    4 bytes");
        label("file-marker", file.magic() + "    End of file");
    }

    private Label label(String style, String text) {
        Label line = new Label(text);
        line.getStyleClass().add(style);
        line.setMaxWidth(Double.MAX_VALUE);
        line.setWrapText(true);
        layout.getChildren().add(line);
        return line;
    }

    private static String sizeOf(long bytes) {
        if (bytes < 1024) return bytes + " B";
        return bytes < 1048576 ? format("%.1f KiB", bytes / 1024d) : format("%.1f MiB", bytes / 1048576d);
    }

    private static String format(String pattern, Object... args) {
        return String.format(Locale.US, pattern, args);
    }
}
