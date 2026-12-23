package org.eugene.ui;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

final class SchemaExplorer extends VBox {
    private final TreeView<SchemaField> tree = new TreeView<>();
    private final TextField search = new TextField();
    private final ListView<String> json = new ListView<>();
    private final Label empty = new Label("Open a file to view its schema");
    private final Label path = new Label();
    private final ToggleButton fields = new ToggleButton("Tree");
    private final ToggleButton source = new ToggleButton("JSON");
    private final Predicate<String> highlight;
    private TreeItem<SchemaField> original;
    private List<SchemaField> roots = List.of();
    private String formatted = "";

    SchemaExplorer(Predicate<String> highlight) {
        this.highlight = highlight;
        getStyleClass().add("explorer");
        setMinSize(0, 0);
        ToggleGroup modes = new ToggleGroup();
        fields.setToggleGroup(modes);
        source.setToggleGroup(modes);
        fields.setSelected(true);
        modes.selectedToggleProperty().addListener((obs, old, selected) -> {
            if (selected == null) modes.selectToggle(old);
        });
        Button expand = action("Expand all", ViewerIcon.EXPAND, () -> expandAll(tree.getRoot(), true));
        Button collapse = action("Collapse all", ViewerIcon.COLLAPSE, () -> expandAll(tree.getRoot(), false));
        Button copy = action("Copy schema", ViewerIcon.COPY, () -> copy(formatted));
        copy.disableProperty().bind(javafx.beans.binding.Bindings.isEmpty(json.getItems()));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox controls = new HBox(2, fields, source, space, expand, collapse, copy);
        controls.getStyleClass().add("schema-controls");

        VBox.setMargin(search, new javafx.geometry.Insets(0, 9, 6, 9));
        search.setPromptText("Search fields");
        search.setAccessibleText("Search fields");
        search.textProperty().addListener((obs, old, query) -> filter(query));
        search.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) search.clear();
            if (e.getCode() == KeyCode.ENTER && tree.getExpandedItemCount() > 0) {
                String query = search.getText().strip().toLowerCase(java.util.Locale.ROOT);
                for (int i = 0; i < tree.getExpandedItemCount(); i++) {
                    if (tree.getTreeItem(i).getValue().path().toLowerCase(java.util.Locale.ROOT).contains(query)) {
                        tree.getSelectionModel().select(i);
                        tree.scrollTo(i);
                        break;
                    }
                }
                tree.requestFocus();
            }
        });
        tree.setShowRoot(false);
        tree.setAccessibleText("Schema fields");
        empty.visibleProperty().bind(tree.expandedItemCountProperty().isEqualTo(0));
        tree.setCellFactory(view -> new FieldCell());
        tree.getSelectionModel().selectedItemProperty().addListener((obs, old, item) -> updateHighlight());
        path.getStyleClass().add("field-path");
        path.setMaxWidth(Double.MAX_VALUE);
        path.managedProperty().bind(path.visibleProperty());
        path.visibleProperty().bind(path.textProperty().isNotEmpty());
        tree.setOnKeyPressed(e -> {
            if (e.isShortcutDown() && e.getCode() == KeyCode.C && tree.getSelectionModel().getSelectedItem() != null)
                copy(tree.getSelectionModel().getSelectedItem().getValue().path());
        });

        json.getStyleClass().add("schema");
        json.setAccessibleText("JSON schema");
        json.setPlaceholder(new Label("Open a file to view its schema"));
        json.setCellFactory(view -> new JsonLine());
        json.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        json.setOnKeyPressed(e -> {
            if (e.isShortcutDown() && e.getCode() == KeyCode.C)
                copy(String.join("\n", json.getSelectionModel().getSelectedItems()));
        });
        StackPane results = new StackPane(tree, empty);
        results.setMinSize(0, 0);
        VBox browser = new VBox(search, results, path);
        browser.setMinSize(0, 0);
        VBox.setVgrow(results, Priority.ALWAYS);
        VBox.setVgrow(browser, Priority.ALWAYS);
        VBox.setVgrow(json, Priority.ALWAYS);
        for (var node : List.of(browser, expand, collapse)) {
            node.visibleProperty().bind(fields.selectedProperty());
            node.managedProperty().bind(node.visibleProperty());
        }
        json.visibleProperty().bind(source.selectedProperty());
        json.managedProperty().bind(json.visibleProperty());
        getChildren().addAll(controls, browser, json);
    }

    void updateHighlight() {
        var item = tree.getSelectionModel().getSelectedItem();
        SchemaField field = item == null ? null : item.getValue();
        boolean visible = highlight.test(field == null ? null : field.column());
        String text = field == null ? "" : field.path() + (visible ? "" : " (column hidden)");
        path.setText(text);
        path.setTooltip(field == null ? null : new Tooltip(text));
    }

    private static Button action(String label, ViewerIcon icon, Runnable action) {
        Button button = new Button(null, icon.create());
        button.setAccessibleText(label);
        button.setTooltip(new Tooltip(label));
        button.setOnAction(e -> action.run());
        return button;
    }

    void load(String raw) {
        var parsed = JsonParser.parseString(raw);
        formatted = new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create().toJson(parsed);
        json.getItems().setAll(formatted.lines().toList());
        json.scrollTo(0);
        roots = SchemaField.fields(parsed);
        original = build(roots);
        if (search.getText().isEmpty()) filter("");
        else search.clear();
    }

    private void filter(String query) {
        tree.getSelectionModel().clearSelection();
        empty.setText(formatted.isEmpty() ? "Open a file to view its schema" : "No matching fields");
        TreeItem<SchemaField> root = query.isBlank() ? original : build(SchemaField.filter(roots, query));
        if (!query.isBlank()) expandAll(root, true);
        if (root != null) root.setExpanded(true);
        tree.setRoot(root);
        if (tree.getExpandedItemCount() > 0) tree.scrollTo(0);
    }

    private static TreeItem<SchemaField> build(List<SchemaField> fields) {
        TreeItem<SchemaField> root = new TreeItem<>();
        for (var field : fields) {
            var item = build(field.children());
            item.setValue(field);
            root.getChildren().add(item);
        }
        return root;
    }

    private static void expandAll(TreeItem<SchemaField> root, boolean expanded) {
        if (root == null) return;
        for (var child : root.getChildren()) {
            child.setExpanded(expanded);
            expandAll(child, expanded);
        }
    }

    private static void copy(String value) {
        if (value.isEmpty()) return;
        ClipboardContent content = new ClipboardContent();
        content.putString(value);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static final class FieldCell extends TreeCell<SchemaField> {
        private final Label type = new Label();
        private final ContextMenu menu = new ContextMenu();
        FieldCell() {
            type.getStyleClass().add("field-type");
            setContentDisplay(ContentDisplay.RIGHT);
            setGraphicTextGap(10);
            MenuItem name = new MenuItem("Copy field name");
            MenuItem path = new MenuItem("Copy field path");
            name.setOnAction(e -> copy(getItem().name()));
            path.setOnAction(e -> copy(getItem().path()));
            menu.getItems().addAll(name, path);
        }
        @Override protected void updateItem(SchemaField field, boolean empty) {
            super.updateItem(field, empty);
            boolean blank = empty || field == null;
            setText(blank ? null : field.name());
            type.setText(blank ? null : field.type());
            setGraphic(blank ? null : type);
            setTooltip(blank ? null : new Tooltip(field.path() + "  ·  " + field.type()));
            setContextMenu(blank ? null : menu);
        }
    }

    /** Highlight only visible lines, even for very wide schemas. */
    private static final class JsonLine extends ListCell<String> {
        private static final Pattern KEY = Pattern.compile("^(\\s*\"(?:\\\\.|[^\"\\\\])*+\"\\s*:\\s*)(.*)$");
        @Override protected void updateItem(String line, boolean empty) {
            super.updateItem(line, empty);
            if (empty || line == null) {
                setGraphic(null);
                return;
            }
            var matcher = KEY.matcher(line);
            String key = matcher.matches() ? matcher.group(1) : "";
            String value = line.substring(key.length());
            Text property = new Text(key);
            property.getStyleClass().add("json-key");
            Text literal = new Text(value);
            literal.getStyleClass().add(value.stripLeading().startsWith("\"") ? "json-string" : "json-value");
            setGraphic(new HBox(property, literal));
        }
    }
}
