package org.eugene.ui;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;

import javafx.animation.PauseTransition;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.eugene.controller.Renderer;
import org.eugene.ui.FolderIndex.Entry;

final class FolderExplorer extends VBox {
    final ToggleButton toggle = new ToggleButton("Files", ViewerIcon.FILES.create());
    private final Stage owner;
    private final Renderer renderer;
    private final Label noResults = new Label("No matching files");
    private final Label title = new Label();
    private final TextField search = new TextField();
    private final TreeView<Entry> tree = new TreeView<>();
    private final PauseTransition delay = new PauseTransition(Duration.millis(160));
    private Entry folder;
    private Item original;
    private Path active;

    FolderExplorer(Stage owner, Renderer renderer) {
        this.owner = owner;
        this.renderer = renderer;
        setMinSize(155, 0);
        setPrefWidth(245);
        getStyleClass().addAll("explorer", "folder-explorer");
        toggle.setTooltip(new Tooltip("Toggle file explorer"));
        toggle.setVisible(false);
        toggle.managedProperty().bind(toggle.visibleProperty());
        title.setMinWidth(0);
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        var controls = new HBox(2, title,
                ExplorerSupport.action("Refresh folder", ViewerIcon.REFRESH, () -> open(folder.path())),
                ExplorerSupport.action("Collapse all", ViewerIcon.COLLAPSE, () -> {
                    if (tree.getRoot() != null) {
                        for (var child : tree.getRoot().getChildren()) ((Item) child).collapse();
                    }
                }));
        controls.getStyleClass().add("schema-controls");
        search.setPromptText("Search files");
        search.setAccessibleText("Search files");
        VBox.setMargin(search, new Insets(0, 8, 5, 8));
        delay.setOnFinished(e -> filter());
        search.textProperty().addListener((o, old, value) -> delay.playFromStart());
        search.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) search.clear();
        });
        tree.setShowRoot(false);
        tree.setAccessibleText("Files");
        tree.setFixedCellSize(29);
        tree.setCellFactory(view -> new FileCell());
        tree.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                var item = tree.getSelectionModel().getSelectedItem();
                if (item != null) activate(item);
                e.consume();
            }
        });
        VBox.setVgrow(tree, Priority.ALWAYS);
        noResults.visibleProperty().bind(tree.rootProperty().isNull());
        noResults.managedProperty().bind(noResults.visibleProperty());
        noResults.getStyleClass().add("field-path");
        getChildren().addAll(controls, search, noResults, tree);
    }

    void choose() {
        var chooser = new DirectoryChooser();
        chooser.setTitle("Open Folder");
        File initial = folder == null ? renderer.initialDirectory() : folder.path().toFile();
        if (initial != null && initial.isDirectory()) chooser.setInitialDirectory(initial);
        File selected = chooser.showDialog(owner);
        if (selected != null) open(selected.toPath());
    }

    void open(Path path) {
        var index = FileProgress.run(owner, "Open Folder", new Task<FolderIndex>() {
            @Override protected FolderIndex call() throws Exception { return FolderIndex.scan(path); }
        });
        if (index == null) return;
        if (index.root().children().isEmpty() && (folder == null || !folder.path().equals(index.root().path()))) {
            Notifier.warn("No accessible Parquet, ORC or Avro files found in " + path);
            return;
        }
        show(index.root());
        if (index.unreadable() > 0) Notifier.warn("Skipped inaccessible entries: " + index.unreadable());
    }

    void show(Entry root) {
        boolean refresh = folder != null && folder.path().equals(root.path());
        if (!refresh) {
            if (renderer.rows() != null) renderer.closeFile();
            clearActive();
            search.clear();
        }
        delay.stop();
        folder = root;
        original = new Item(root, false);
        title.setText(root.name());
        title.setTooltip(new Tooltip(root.path().toString()));
        filter();
        toggle.setVisible(true);
        toggle.setSelected(true);
    }

    void close() {
        toggle.setSelected(false);
        toggle.setVisible(false);
        folder = null;
        original = null;
        active = null;
        search.clear();
        delay.stop();
        tree.setRoot(null);
    }

    void clearActive() {
        active = null;
        tree.getSelectionModel().clearSelection();
        tree.refresh();
    }

    private void filter() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        if (folder == null) return;
        noResults.setText(folder.children().isEmpty() ? "No supported files" : "No matching files");
        Entry match = folder.children().isEmpty() ? null : folder.matching(query);
        tree.setRoot(match == null ? null : query.isEmpty() ? original : new Item(match, true));
        if (match != null) tree.getRoot().setExpanded(true);
    }

    private void activate(TreeItem<Entry> item) {
        Entry entry = item.getValue();
        if (entry.directory()) {
            item.setExpanded(!item.isExpanded());
        } else if (!entry.path().equals(active)) {
            if (renderer.openLocalFile(entry.path().toFile())) active = entry.path();
            else tree.getSelectionModel().clearSelection();
            tree.refresh();
        }
    }

    // Keep collapsed subtrees out of the JavaFX scene model until first expanded.
    private static final class Item extends TreeItem<Entry> {
        private boolean initialized;
        private final boolean expand;
        Item(Entry entry, boolean expand) {
            super(entry);
            this.expand = expand;
            if (expand && entry.directory()) setExpanded(true);
        }
        void collapse() {
            setExpanded(false);
            if (initialized) for (var child : getChildren()) ((Item) child).collapse();
        }
        @Override public boolean isLeaf() { return !getValue().directory(); }
        @Override public ObservableList<TreeItem<Entry>> getChildren() {
            var children = super.getChildren();
            if (!initialized && !isLeaf()) {
                initialized = true;
                children.setAll(getValue().children().stream().map(e -> new Item(e, expand)).toList());
            }
            return children;
        }
    }

    private final class FileCell extends TreeCell<Entry> {
        private final javafx.scene.Node fileIcon = ViewerIcon.FILE.create();
        private final javafx.scene.Node folderIcon = ViewerIcon.FOLDER.create();

        FileCell() {
            setOnMouseClicked(event -> {
                if (isEmpty() || event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 1) return;
                var arrow = getDisclosureNode();
                if (arrow != null && arrow.isVisible()
                        && arrow.getBoundsInParent().contains(event.getX(), event.getY())) return;
                activate(getTreeItem());
            });
        }

        @Override protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            boolean blank = empty || entry == null;
            setText(blank ? null : entry.name());
            setGraphic(blank ? null : (entry.directory() ? folderIcon : fileIcon));
            setTooltip(blank ? null : new Tooltip(entry.path().toString()));
            pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("current"),
                    !blank && entry.path().equals(active));
        }
    }
}
