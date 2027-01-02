package org.eugene.ui;

import javafx.concurrent.Task;
import javafx.scene.Cursor;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.eugene.core.parquet.FooterSource;
import org.eugene.controller.ParquetDataset;
import org.eugene.model.ParquetLayout;

import java.util.List;
import java.util.Locale;

import static org.eugene.ui.FooterTree.*;

final class ParquetInspector extends VBox {
    private final TreeView<Entry> tree = new TreeView<>();
    private final Label summary = new Label();
    private final ComboBox<String> files = new ComboBox<>();
    private ParquetDataset dataset;
    private ParquetLayout current;
    private Task<FooterSource.Footer> pending;

    ParquetInspector() {
        getStyleClass().add("inspector");
        summary.getStyleClass().add("layout-summary");
        tree.setShowRoot(false);
        tree.setFixedCellSize(30);
        tree.setCellFactory(view -> new FieldCell());
        tree.setOnKeyPressed(event -> {
            var item = tree.getSelectionModel().getSelectedItem();
            if (event.isShortcutDown() && event.getCode() == KeyCode.C && item != null) {
                copy(item.getValue().value());
                event.consume();
            }
        });
        VBox.setVgrow(tree, Priority.ALWAYS);
        files.getSelectionModel().selectedIndexProperty().addListener((o, old, selected) -> {
            int index = selected.intValue();
            if (dataset == null || index < 0) return;
            if (index > 0) inspect(dataset.parts().get(index - 1).pages().layout());
            else overview(dataset);
        });
        files.setAccessibleText("Inspect dataset or file");
        files.setMaxWidth(Double.MAX_VALUE);
        files.setVisible(false);
        files.managedProperty().bind(files.visibleProperty());
        VBox.setMargin(files, new javafx.geometry.Insets(10, 10, 0, 10));
        getChildren().addAll(files, summary, tree);
        setMinSize(0, 0);
        setVisible(false);
        sceneProperty().addListener((observable, old, scene) -> showIfNeeded());
    }

    void loadDataset(ParquetDataset dataset) {
        this.dataset = null;
        files.getItems().setAll("Dataset overview");
        files.getItems().addAll(dataset.parts().stream().map(part -> part.relative()).toList());
        files.getSelectionModel().selectFirst();
        files.setVisible(true);
        this.dataset = dataset;
        overview(dataset);
    }

    private void overview(ParquetDataset dataset) {
        inspect(null);
        summary.setText(format("%,d files  ·  %,d rows", dataset.parts().size(), dataset.size()));
        var root = leaf("", "");
        root.getChildren().add(leaf("Folder", dataset.root().toString()));
        root.getChildren().add(leaf("On Disk", sizeOf(dataset.bytes())));
        root.getChildren().add(leaf("Row Groups", format("%,d", dataset.parts().stream()
                .mapToLong(p -> p.pages().layout().groupCount()).sum())));
        for (var key : dataset.partitions()) {
            root.getChildren().add(leaf("Partition", key.name()));
        }
        for (var skipped : dataset.skipped()) {
            root.getChildren().add(leaf("Skipped", skipped.path() + " — " + skipped.reason()));
        }
        root.setExpanded(true);
        tree.setRoot(root);
    }

    void load(ParquetLayout file) {
        dataset = null;
        files.getItems().clear();
        files.setVisible(false);
        inspect(file);
    }

    private void inspect(ParquetLayout file) {
        if (pending != null) pending.cancel();
        current = file;
        tree.setRoot(null);
        setVisible(file != null || files.isVisible());
        showIfNeeded();
    }

    private void showIfNeeded() {
        if (current == null || getScene() == null || tree.getRoot() != null) return;
        var file = current;
        summary.setText(format("%,d rows  ·  %,d row group%s", file.rows(),
                file.groupCount(), file.groupCount() == 1 ? "" : "s"));
        var root = leaf("", "");
        var data = leaf("Data", sizeOf(file.compressedBytes()));
        int previous = 0;
        for (var group : file.preview()) {
            int skipped = group.number() - previous - 1;
            if (skipped > 0) data.getChildren().add(leaf("⋯", format("%,d groups omitted", skipped)));
            data.getChildren().add(branch(format("Row Group %,d", group.number()),
                    format("%,d rows", group.rows()), () -> List.of(
                    leaf("Row Range", group.rows() == 0 ? "Empty" :
                            format("%,d–%,d", group.firstRow(), group.firstRow() + group.rows() - 1)),
                    leaf("Column Chunks", format("%,d", file.columns())),
                    leaf("On Disk", format("%,d B", group.compressedBytes())))));
            previous = group.number();
        }
        var footer = leaf("Footer", "Loading…");
        root.getChildren().addAll(List.of(leaf("File Header", file.magic()), data,
                footer, leaf("End Magic", file.magic())));
        root.setExpanded(true);
        data.setExpanded(true);
        tree.setRoot(root);
        tree.scrollTo(0);

        var task = new Task<FooterSource.Footer>() {
            @Override protected FooterSource.Footer call() throws Exception {
                return file.source().read();
            }
        };
        pending = task;
        task.setOnSucceeded(event -> {
            if (current != file) return;
            pending = null;
            var raw = task.getValue();
            footer.setValue(new Entry("Footer", format("%,d B", raw.bytes())));
            footer.getChildren().setAll(fields(raw.metadata(), file.columns()));
            footer.setExpanded(true);
        });
        task.setOnFailed(event -> {
            if (current != file) return;
            pending = null;
            footer.setValue(new Entry("Footer", "Unavailable"));
            footer.getChildren().add(leaf("Details", java.util.Objects.toString(task.getException().getMessage(), "Unable to read metadata")));
            footer.setExpanded(true);
        });
        var thread = new Thread(task, "parquet-footer");
        thread.setDaemon(true);
        thread.start();
    }

    private static class FieldCell extends TreeCell<Entry> {
        private final Label name = new Label();
        private final Label value = new Label();
        private final HBox line = new HBox(8, name, value);
        private final MenuItem copyKey = new MenuItem("Copy key");
        private final MenuItem copyValue = new MenuItem("Copy value");
        private final ContextMenu menu = new ContextMenu(copyKey, copyValue);

        FieldCell() {
            // Handle the arrow and the rest of the cell together, before TreeCell's
            // separate disclosure and double-click handlers can toggle it again.
            addEventFilter(MouseEvent.MOUSE_PRESSED, this::handleBranchClick);
            addEventFilter(MouseEvent.MOUSE_RELEASED, this::handleBranchClick);
            addEventFilter(MouseEvent.MOUSE_CLICKED, this::handleBranchClick);
            line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            value.getStyleClass().add("field-value");
            copyKey.setOnAction(event -> copy(getItem().name()));
            copyValue.setOnAction(event -> copy(getItem().value()));
        }

        private void handleBranchClick(MouseEvent event) {
            var item = getTreeItem();
            if (isEmpty() || item == null || item.isLeaf() || event.getButton() != MouseButton.PRIMARY
                    || event.isPopupTrigger()) return;
            event.consume();
            if (event.getEventType() == MouseEvent.MOUSE_CLICKED && event.isStillSincePress()) {
                getTreeView().requestFocus();
                getTreeView().getSelectionModel().clearAndSelect(getIndex());
                item.setExpanded(!item.isExpanded());
            }
        }

        @Override protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            setCursor(!empty && getTreeItem() != null && !getTreeItem().isLeaf() ? Cursor.HAND : null);
            getStyleClass().removeAll("section", "marker");
            setGraphic(null);
            setContextMenu(null);
            setTooltip(null);
            if (empty || entry == null) return;
            int depth = getTreeView().getTreeItemLevel(getTreeItem()) - 1;
            if (depth == 0) {
                boolean marker = entry.name().equals("File Header") || entry.name().equals("End Magic");
                getStyleClass().add(marker ? "marker" : "section");
            }
            name.setText(entry.name());
            String shown = entry.value();
            if (depth == 1 && entry.name().equals("Created By")) {
                shown = shown.split(" \\(build ", 2)[0].replace(" version ", " ");
            } else if (depth == 1 && entry.name().equals("Num Rows")) {
                shown = format("%,d", Long.parseLong(shown));
            }
            value.setText(shown.replace('\n', ' ').replace('\r', ' '));
            line.prefWidthProperty().bind(getTreeView().widthProperty().subtract(49 + depth * 10));
            value.maxWidthProperty().bind(line.prefWidthProperty().multiply(.53));
            setGraphic(line);
            String hint = entry.name() + "\n" + entry.value();
            if (depth == 0) hint += switch (entry.name()) {
                case "File Header", "End Magic" -> "\n4-byte Parquet magic number";
                case "Data" -> "\nSum of compressed column chunk sizes";
                case "Footer" -> "\nSize stored in the 4-byte length field before the end magic";
                default -> "";
            };
            if (hint.length() > 1500) hint = hint.substring(0, 1500) + "…\nCopy for full value";
            var tooltip = new Tooltip(hint);
            tooltip.setMaxWidth(460);
            tooltip.setWrapText(true);
            setTooltip(tooltip);
            setContextMenu(menu);
        }
    }

    private static void copy(String text) {
        var content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    static String sizeOf(long bytes) {
        if (bytes < 1024) return bytes + " B";
        return bytes < 1048576 ? format("%.1f KiB", bytes / 1024d) : format("%.1f MiB", bytes / 1048576d);
    }

    private static String format(String pattern, Object... args) {
        return String.format(Locale.US, pattern, args);
    }
}
