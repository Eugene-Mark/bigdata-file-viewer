package org.eugene.ui;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import org.eugene.core.parquet.filter.DuckDbFilterEngine;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.StyleClassedTextArea;

import org.eugene.controller.ViewerRows;
import java.util.List;
import java.util.function.Predicate;

import static org.eugene.ui.ExplorerSupport.*;

final class SchemaExplorer extends VBox {
    private final TreeView<SchemaField> tree = new TreeView<>();
    private final TextField search = new TextField();
    private final StyleClassedTextArea json = jsonArea("JSON schema");
    private final Label empty = new Label("Open a file to view its schema");
    private final Label path = new Label();
    private final ToggleButton fields = new ToggleButton("Tree");
    private final ToggleButton source = new ToggleButton("JSON");
    private final ToggleButton sql = new ToggleButton("SQL");
    private final StyleClassedTextArea ddl = jsonArea("DuckDB CREATE TABLE");
    private ViewerRows file;
    private Task<String> generation;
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
        sql.setToggleGroup(modes);
        sql.setTooltip(new Tooltip("Generate CREATE TABLE for DuckDB"));
        sql.setVisible(false);
        sql.managedProperty().bind(sql.visibleProperty());
        sql.setOnAction(event -> {
            if (sql.isSelected() && ddl.getLength() == 0 && generation == null) generateSql();
        });
        fields.setSelected(true);
        modes.selectedToggleProperty().addListener((obs, old, selected) -> {
            if (selected == null) modes.selectToggle(old);
        });
        Button expand = action("Expand all", ViewerIcon.EXPAND, () -> expandAll(tree.getRoot(), true));
        Button collapse = action("Collapse all", ViewerIcon.COLLAPSE, () -> expandAll(tree.getRoot(), false));
        Button copy = action("Copy schema", ViewerIcon.COPY, () -> copy(sql.isSelected() ? ddl.getText() : formatted));
        copy.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> (sql.isSelected() ? ddl : json).getLength() == 0,
                sql.selectedProperty(), ddl.lengthProperty(), json.lengthProperty()));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox controls = new HBox(2, fields, source, sql, space, expand, collapse, copy);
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

        json.setPlaceholder(new Label("Open a file to view its schema"));
        var jsonPane = new VirtualizedScrollPane<>(json);
        jsonPane.setMinSize(0, 0);
        StackPane results = new StackPane(tree, empty);
        results.setMinSize(0, 0);
        VBox browser = new VBox(search, results, path);
        browser.setMinSize(0, 0);
        VBox.setVgrow(results, Priority.ALWAYS);
        VBox.setVgrow(browser, Priority.ALWAYS);
        VBox.setVgrow(jsonPane, Priority.ALWAYS);
        for (var node : List.of(browser, expand, collapse)) {
            node.visibleProperty().bind(fields.selectedProperty());
            node.managedProperty().bind(node.visibleProperty());
        }
        jsonPane.visibleProperty().bind(source.selectedProperty());
        jsonPane.managedProperty().bind(jsonPane.visibleProperty());
        var sqlPane = new VirtualizedScrollPane<>(ddl);
        sqlPane.setMinSize(0, 0);
        VBox.setVgrow(sqlPane, Priority.ALWAYS);
        sqlPane.visibleProperty().bind(sql.selectedProperty());
        sqlPane.managedProperty().bind(sqlPane.visibleProperty());
        getChildren().addAll(controls, browser, jsonPane, sqlPane);
    }

    private void generateSql() {
        ViewerRows input = file;
        ddl.setPlaceholder(new Label("Reading schema…"));
        var work = new Task<String>() {
            @Override protected String call() throws Exception {
                String name = input.dataset() == null ? input.localFile().getFileName().toString() : input.dataset().name();
                int dot = name.lastIndexOf('.');
                try (var engine = new DuckDbFilterEngine(input.localFile(), input.dataset())) {
                    return engine.createTableSql(input.dataset() == null && dot > 0 ? name.substring(0, dot) : name);
                }
            }
        };
        generation = work;
        work.setOnSucceeded(event -> {
            if (generation != work) return;
            generation = null;
            ddl.replaceText(work.getValue());
            ddl.setStyleSpans(0, FilterSyntax.highlightDdl(work.getValue()));
            ddl.getUndoManager().forgetHistory();
            ddl.moveTo(0);
        });
        work.setOnFailed(event -> {
            if (generation != work) return;
            generation = null;
            var message = new Label("Cannot generate SQL. " + work.getException().getMessage());
            message.setWrapText(true);
            ddl.setPlaceholder(message);
        });
        var worker = new Thread(work, "schema-sql");
        worker.setDaemon(true);
        worker.start();
    }

    private void resetSql(ViewerRows input) {
        if (generation != null) generation.cancel();
        generation = null;
        if (sql.isSelected()) fields.setSelected(true);
        ddl.clear();
        ddl.getUndoManager().forgetHistory();
        file = input;
        sql.setVisible(input != null);
    }

    void updateHighlight() {
        var item = tree.getSelectionModel().getSelectedItem();
        SchemaField field = item == null ? null : item.getValue();
        boolean visible = highlight.test(field == null ? null : field.column());
        String text = field == null ? "" : field.path() + (visible ? "" : " (column hidden)");
        path.setText(text);
        path.setTooltip(field == null ? null : new Tooltip(text));
    }

    void clear() {
        resetSql(null);
        formatted = "";
        json.clear();
        json.getUndoManager().forgetHistory();
        roots = List.of();
        original = null;
        search.clear();
        filter("");
    }

    void load(String raw, ViewerRows input) {
        resetSql(input);
        var parsed = JsonParser.parseString(raw);
        formatted = new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create().toJson(parsed);
        renderJson(json, formatted);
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
}
