package org.eugene.ui;

import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class FileDrop {
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("file-drop");

    private FileDrop() {}

    static void install(Node root, Consumer<File> open) {
        root.addEventFilter(DragEvent.DRAG_OVER, event -> {
            if (!event.getDragboard().hasFiles()) return;
            event.acceptTransferModes(TransferMode.COPY);
            root.pseudoClassStateChanged(ACTIVE, event.isAccepted());
            event.consume();
        });
        root.setOnDragExited(event -> root.pseudoClassStateChanged(ACTIVE, false));
        root.addEventFilter(DragEvent.DRAG_DROPPED, event -> {
            root.pseudoClassStateChanged(ACTIVE, false);
            if (!event.getDragboard().hasFiles()) return;
            var files = List.copyOf(event.getDragboard().getFiles());
            String error = validate(files);
            event.setDropCompleted(error == null);
            event.consume();
            // Finish the native drag before opening a modal progress or warning dialog.
            Platform.runLater(() -> {
                if (error != null) Notifier.warn(error);
                else open.accept(files.get(0));
            });
        });
    }

    static String validate(List<File> files) {
        if (files.size() != 1) return "Drop one file at a time.";
        File file = files.get(0);
        if (file.isDirectory()) return "Drop a file instead of a folder.";
        if (!file.isFile() || !file.canRead()) return "Cannot read " + file.getName();
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".parquet") || name.endsWith(".avro") || name.endsWith(".orc")
                || !name.contains(".")) return null;
        return "Choose a Parquet, ORC or Avro file.";
    }
}
