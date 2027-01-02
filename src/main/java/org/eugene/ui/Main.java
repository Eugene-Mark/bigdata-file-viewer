package org.eugene.ui;

import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import org.eugene.controller.Renderer;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Stage;

public class Main {
    private final Stage stage;
    private final Table table;
    private final Dashboard dashboard;
    private FolderExplorer files;
    private Renderer renderer;

    public void open(java.io.File file) {
        if (file.isDirectory()) files.open(file.toPath());
        else if (renderer.openLocalFile(file)) files.close();
    }

    public Main(Stage stage, Table table, Dashboard dashboard) {
        this.stage = stage;
        this.table = table;
        this.dashboard = dashboard;
    }

    public void initUI(Renderer renderer) {
        VBox root = (VBox) stage.getScene().getRoot();
        // JavaFX's logical Monospaced font can resolve to a thin Courier face on macOS.
        var families = Font.getFamilies();
        if (families.contains("Menlo")) root.getStyleClass().add("menlo");
        else if (families.contains("Consolas")) root.getStyleClass().add("consolas");
        else if (families.contains("DejaVu Sans Mono")) root.getStyleClass().add("dejavu");

        VBox grid = new VBox();
        grid.setMinSize(300, 140);
        grid.setAlignment(javafx.geometry.Pos.CENTER);
        table.setVBox(grid);

        this.renderer = renderer;
        files = new FolderExplorer(stage, renderer);
        table.bindFolderHint(files.toggle.selectedProperty());
        CustomizedMenuBar menu = new CustomizedMenuBar(stage, renderer, table, files);
        Dock workspace = new Dock(grid);
        var schema = workspace.addTool("Schema Explorer", "Schema Explorer", dashboard.schema(),
                ViewerIcon.SCHEMA);
        var inspector = workspace.addTool("Inspector", "Parquet Inspector", dashboard.inspector(), ViewerIcon.INSPECTOR);
        var statistics = workspace.addTool("Statistics", "Column Statistics", table.statistics, ViewerIcon.STATISTICS);
        statistics.setId("statistics-toggle");
        statistics.selectedProperty().addListener((o, old, selected) -> table.statistics.expand(selected));
        schema.selectedProperty().addListener((o, old, selected) -> {
            if (selected) dashboard.schema().updateHighlight();
            else table.highlightColumn(null);
        });
        var layout = new SplitPane(workspace);
        SplitPane.setResizableWithParent(files, false);
        files.toggle.selectedProperty().addListener((o, old, selected) -> {
            if (selected) {
                layout.getItems().add(0, files);
                layout.setDividerPosition(0, layout.getWidth() > 0 ? files.getPrefWidth() / layout.getWidth() : .22);
            } else {
                if (files.getWidth() > 0) files.setPrefWidth(files.getWidth());
                layout.getItems().remove(files);
            }
        });
        VBox.setVgrow(layout, Priority.ALWAYS);
        var toolbar = menu.createToolbar(schema, inspector, statistics);
        schema.setSelected(true);
        root.getChildren().addAll(menu, toolbar, layout, dashboard.statusBar());
        FileDrop.install(root, this::open);
    }

    /** A single optional right pane. Keep tool instances alive while switching. */
    static final class Dock extends SplitPane {
        private final ToggleGroup tools = new ToggleGroup();
        private final BorderPane panel = new BorderPane();
        private double position = .68;

        Dock(Node grid) {
            getItems().add(grid);
            panel.setMinSize(270, 0);
            SplitPane.setResizableWithParent(panel, false);
            tools.selectedToggleProperty().addListener((o, old, selected) -> {
                if (selected == null) {
                    if (getItems().contains(panel)) {
                        position = getDividerPositions()[0];
                        getItems().remove(panel);
                    }
                    panel.setCenter(null);
                    return;
                }
                panel.setCenter((Node) selected.getUserData());
                if (!getItems().contains(panel)) {
                    getItems().add(panel);
                    setDividerPosition(0, position);
                }
            });
        }

        ToggleButton addTool(String label, String title, Node content, ViewerIcon icon) {
            var button = new ToggleButton(label, icon.create());
            button.setUserData(content);
            button.setToggleGroup(tools);
            button.setAccessibleText("Toggle " + title);
            button.setTooltip(new Tooltip(title));
            button.visibleProperty().bind(content.visibleProperty());
            button.managedProperty().bind(button.visibleProperty());
            button.visibleProperty().addListener((o, old, visible) -> {
                if (!visible) button.setSelected(false);
            });
            return button;
        }
    }
}
