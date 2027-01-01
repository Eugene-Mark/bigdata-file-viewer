package org.eugene.ui;

import javafx.concurrent.Task;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ProgressBar;
import javafx.stage.Stage;

/** Keep file operations off the FX thread. Wait for cleanup before dismissing on cancellation. */
public final class FileProgress {
    private FileProgress() {}

    public static <T> T run(Stage owner, String title, Task<T> work) {
        return run(owner, title, work, () -> {});
    }

    static <T> T run(Stage owner, String title, Task<T> work, Runnable cancelWork) {
        var dialog = new ViewerDialog<Void>(owner, title);
        dialog.setHeaderText(title);
        var bar = new ProgressBar();
        bar.setPrefWidth(320);
        bar.progressProperty().bind(work.progressProperty());
        var pane = dialog.getDialogPane();
        pane.setContent(bar);
        pane.getButtonTypes().add(ButtonType.CANCEL);
        Thread worker = new Thread(work, "viewer-file");
        worker.setDaemon(true);
        var cancel = pane.lookupButton(ButtonType.CANCEL);
        dialog.setOnCloseRequest(event -> {
            if (!work.isDone()) {
                event.consume();
                cancel.setDisable(true);
                dialog.setHeaderText("Cancelling…");
                worker.interrupt();
                cancelWork.run();
            }
        });
        work.setOnSucceeded(event -> dialog.close());
        work.setOnFailed(event -> dialog.close());
        work.setOnCancelled(event -> dialog.close());
        dialog.setOnShown(event -> worker.start());
        dialog.showAndWait();
        if (cancel.isDisabled()) return null;
        if (work.getException() != null) {
            Notifier.error(title + " failed. " + work.getException());
        }
        return work.getValue();
    }
}
