package org.eugene.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.stage.Window;
import org.fxmisc.flowless.VirtualizedScrollPane;

import java.util.Locale;

import static org.eugene.ui.ExplorerSupport.*;

final class CellInspector {
    private CellInspector() {}

    static void show(Window owner, long row, String column, String type, String text, java.nio.file.Path localParquet) {
        var dialog = new ViewerDialog<Void>(owner, "Cell Inspector");
        dialog.setResizable(true);
        var pane = dialog.getDialogPane();
        pane.getStyleClass().add("cell-inspector");
        var title = new Label(column);
        title.getStyleClass().add("cell-name");
        title.setTooltip(new Tooltip(column));
        var info = new Label(String.format(Locale.US, "Row %,d  ·  %s", row, type));
        info.getStyleClass().add("format-hint");
        info.setMinWidth(Region.USE_PREF_SIZE);
        var header = new HBox(12, title, spacer(), info);
        header.setAlignment(Pos.CENTER_LEFT);

        var value = CellValue.parse(column, type, text);
        boolean binary = localParquet != null && type.equals("BYTES") && text != null
                && text.length() % 2 == 0 && text.matches("[a-fA-F0-9]*");
        var body = binary ? BinaryPreview.view(text, localParquet)
                : value == null ? scalar(text) : nested(value, text);
        body.getStyleClass().add("explorer");
        body.setMinSize(0, 0);
        VBox.setVgrow(body, Priority.ALWAYS);
        var content = new VBox(12, header, body);
        content.setPrefSize(Math.min(680, owner.getWidth() * .9), value == null && !binary ? 320 : 490);
        pane.setContent(content);
        pane.getButtonTypes().add(ButtonType.CLOSE);
        pane.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                e.consume();
                dialog.close();
            }
        });
        dialog.showAndWait();
    }

    private static Region spacer() {
        var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    private static HBox controls(Node... nodes) {
        var bar = new HBox(4, nodes);
        bar.getStyleClass().add("schema-controls");
        return bar;
    }

    private static void modes(ToggleButton first, ToggleButton... others) {
        var group = new ToggleGroup();
        group.getToggles().add(first);
        group.getToggles().addAll(others);
        first.setSelected(true);
        group.selectedToggleProperty().addListener((obs, old, current) -> {
            if (current == null) group.selectToggle(old);
        });
    }

    private static VBox scalar(String text) {
        var area = new TextArea(text == null ? "NULL" : text);
        area.setEditable(false);
        area.setWrapText(true);
        area.setAccessibleText("Cell value");
        area.getStyleClass().add("schema");
        VBox.setVgrow(area, Priority.ALWAYS);
        var bar = controls();
        var visible = new ToggleButton("Show Invisible Characters");
        if (text == null || text.isEmpty()) {
            bar.getChildren().add(new Label(text == null ? "Null value" : "Empty string"));
        } else {
            visible.selectedProperty().addListener((o, old, on) -> area.setText(on ? ColumnFormat.visible(text) : text));
            bar.getChildren().add(visible);
        }
        var copy = action("Copy original value", ViewerIcon.COPY, () -> copy(text == null ? "NULL" : text));
        bar.getChildren().addAll(spacer(), copy);
        var box = new VBox(6, bar, area);
        if (text != null) {
            var size = new Label(CellValue.size(text));
            size.getStyleClass().add("format-hint");
            box.getChildren().add(size);
        }
        return box;
    }

    private static VBox nested(CellValue value, String raw) {
        var tree = new TreeView<CellValue>();
        tree.setAccessibleText("Cell values");
        var root = branch(value, "");
        int fieldWidth = Math.max(160, 92 + depth(root) * ValueCell.INDENT);
        tree.setCellFactory(view -> new ValueCell(fieldWidth));
        root.setExpanded(true);
        tree.setRoot(root);
        var empty = new Label("No matching fields or values");
        empty.visibleProperty().bind(tree.rootProperty().isNull());
        var results = new StackPane(tree, empty);
        results.setMinSize(0, 0);
        VBox.setVgrow(results, Priority.ALWAYS);
        var path = new Label();
        path.getStyleClass().add("field-path");
        path.setMaxWidth(Double.MAX_VALUE);
        var selection = tree.getSelectionModel();
        selection.selectedItemProperty().addListener((obs, old, item) -> {
            String key = item == null ? "" : item.getValue().path();
            path.setText(key);
            path.setTooltip(new Tooltip(key));
        });
        selection.select(root);
        var search = new TextField();
        search.setPromptText("Search fields or values");
        search.setAccessibleText(search.getPromptText());
        VBox.setMargin(search, new Insets(0, 9, 6, 9));
        search.textProperty().addListener((obs, old, query) -> {
            String term = query.strip().toLowerCase(Locale.ROOT);
            var filtered = term.isEmpty() ? root : branch(value, term);
            selection.clearSelection();
            tree.setRoot(filtered);
            if (filtered != null) {
                filtered.setExpanded(true);
                tree.scrollTo(0);
                selection.select(filtered);
            }
        });
        search.setOnAction(event -> {
            String term = search.getText().strip().toLowerCase(Locale.ROOT);
            for (int i = 0; i < tree.getExpandedItemCount(); i++) {
                if (tree.getTreeItem(i).getValue().matches(term)) {
                    selection.select(i);
                    tree.scrollTo(i);
                    tree.requestFocus();
                    break;
                }
            }
        });
        var copyValue = new Button("Copy Value");
        var copyPath = new Button("Copy Path");
        copyValue.setOnAction(e -> copy(selection.getSelectedItem().getValue().copyValue()));
        copyPath.setOnAction(e -> copy(selection.getSelectedItem().getValue().path()));
        copyValue.disableProperty().bind(selection.selectedItemProperty().isNull());
        copyPath.disableProperty().bind(selection.selectedItemProperty().isNull());
        tree.setOnKeyPressed(e -> {
            if (e.isShortcutDown() && e.getCode() == KeyCode.C) {
                copyValue.fire();
                e.consume();
            }
        });
        HBox footer = controls(path, copyPath, copyValue);
        HBox.setHgrow(path, Priority.ALWAYS);
        var browser = new VBox(search, results, footer);
        var fields = new ToggleButton("Tree");
        var source = new ToggleButton("JSON");
        var original = new ToggleButton("Raw");
        modes(fields, source, original);
        var expand = action("Expand all", ViewerIcon.EXPAND, () -> {
            if (tree.getRoot() != null) {
                tree.getRoot().setExpanded(true);
                expandAll(tree.getRoot(), true);
            }
        });
        var collapse = action("Collapse all", ViewerIcon.COLLAPSE, () -> expandAll(tree.getRoot(), false));
        var copyJson = action("Copy JSON", ViewerIcon.COPY, () -> copy(value.json()));
        var bar = controls(fields, source, original, spacer(), expand, collapse, copyJson);
        copyJson.visibleProperty().bind(original.selectedProperty().not());
        copyJson.managedProperty().bind(copyJson.visibleProperty());
        for (Node node : new Node[]{expand, collapse}) {
            node.visibleProperty().bind(fields.selectedProperty());
            node.managedProperty().bind(node.visibleProperty());
        }
        var body = new BorderPane(browser);
        body.setMinSize(0, 0);
        VBox.setVgrow(body, Priority.ALWAYS);
        var json = jsonArea("Cell JSON");
        json.setWrapText(true);
        var scroll = new VirtualizedScrollPane<>(json);
        fields.getToggleGroup().selectedToggleProperty().addListener((obs, old, selected) -> {
            if (selected == source && json.getLength() == 0) renderJson(json, value.json());
            body.setCenter(selected == source ? scroll : selected == original ? scalar(raw) : browser);
        });
        return new VBox(bar, body);
    }

    private static TreeItem<CellValue> branch(CellValue value, String term) {
        var item = new TreeItem<>(value);
        boolean matched = term.isEmpty() || value.matches(term);
        for (var child : value.children()) {
            var nested = branch(child, matched ? "" : term);
            if (nested != null) item.getChildren().add(nested);
        }
        if (!matched && item.isLeaf()) return null;
        item.setExpanded(!term.isEmpty());
        return item;
    }

    private static int depth(TreeItem<CellValue> node) {
        int levels = 0;
        for (var child : node.getChildren()) levels = Math.max(levels, 1 + depth(child));
        return levels;
    }

    private static final class ValueCell extends TreeCell<CellValue> {
        private static final int INDENT = 18;
        private final int fieldWidth;
        private final Label name = new Label();
        private final Label summary = new Label();
        private final HBox row = new HBox(14, name, summary);

        ValueCell(int fieldWidth) {
            this.fieldWidth = fieldWidth;
            setStyle("-fx-indent: " + INDENT + ";");
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            row.setAlignment(Pos.CENTER_LEFT);
            name.setMinWidth(USE_PREF_SIZE);
            summary.getStyleClass().add("cell-summary");
        }

        @Override protected void updateItem(CellValue value, boolean empty) {
            super.updateItem(value, empty);
            if (empty || value == null) {
                setGraphic(null);
                setTooltip(null);
                setAccessibleText(null);
                return;
            }
            // The tree skin already indents the row. Keep the value column stationary.
            int level = getTreeView().getTreeItemLevel(getTreeItem());
            name.setPrefWidth(fieldWidth - level * INDENT);
            name.setText(value.name());
            summary.setText(value.summary());
            setGraphic(row);
            setTooltip(new Tooltip(value.path()));
            setAccessibleText(value.name() + " " + summary.getText());
        }
    }
}
