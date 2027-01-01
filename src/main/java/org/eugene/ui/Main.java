package org.eugene.ui;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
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

        CustomizedMenuBar menu = new CustomizedMenuBar(stage, renderer, table);
        Dock workspace = new Dock(grid);
        var schema = workspace.addTool("Schema Explorer", "Schema Explorer", dashboard.schema(),
                ViewerIcon.SCHEMA, dashboard.schema().controls());
        var inspector = workspace.addTool("Inspector", "Parquet Inspector", dashboard.inspector(), ViewerIcon.INSPECTOR);
        var statistics = workspace.addTool("Statistics", "Column Statistics", table.statistics, ViewerIcon.STATISTICS);
        statistics.setId("statistics-toggle");
        statistics.selectedProperty().addListener((o, old, selected) -> table.statistics.expand(selected));
        schema.selectedProperty().addListener((o, old, selected) -> {
            if (selected) dashboard.schema().updateHighlight();
            else table.highlightColumn(null);
        });
        VBox.setVgrow(workspace, Priority.ALWAYS);
        var toolbar = menu.createToolbar(schema, inspector, statistics);
        schema.setSelected(true);
        root.getChildren().addAll(menu, toolbar, workspace, dashboard.statusBar());
        FileDrop.install(root, renderer::openLocalFile);
    }

    /** A single optional right pane. Keep tool instances alive while switching. */
    static final class Dock extends SplitPane {
        private record Tool(Node content, Node header) {}

        private final ToggleGroup tools = new ToggleGroup();
        private final BorderPane panel = new BorderPane();
        private final BorderPane heading = new BorderPane();
        private double position = .68;

        Dock(Node grid) {
            getItems().add(grid);
            var close = new Button("×");
            close.setAccessibleText("Close panel");
            close.setTooltip(new Tooltip("Close panel"));
            close.setOnAction(event -> tools.selectToggle(null));
            heading.setRight(close);
            heading.getStyleClass().add("heading");
            panel.setTop(heading);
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
                var tool = (Tool) selected.getUserData();
                heading.setCenter(tool.header());
                panel.setCenter(tool.content());
                if (!getItems().contains(panel)) {
                    getItems().add(panel);
                    setDividerPosition(0, position);
                }
            });
        }

        ToggleButton addTool(String label, String title, Node content, ViewerIcon icon) {
            return addTool(label, title, content, icon, new Label(title, icon.create()));
        }

        ToggleButton addTool(String label, String title, Node content, ViewerIcon icon, Node header) {
            var button = new ToggleButton(label, icon.create());
            BorderPane.setAlignment(header, javafx.geometry.Pos.CENTER_LEFT);
            button.setUserData(new Tool(content, header));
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
