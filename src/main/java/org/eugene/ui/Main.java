package org.eugene.ui;

import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tooltip;
import javafx.scene.control.ToggleButton;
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
        Dock inspector = new Dock(grid, dashboard.inspector(),
                "Parquet Inspector", Side.RIGHT, .68, ViewerIcon.INSPECTOR);
        ToggleButton statistics = inspector.addStatistics(table.statistics);
        Dock workspace = new Dock(inspector, dashboard.schema(), "Schema Explorer", Side.LEFT, .26, ViewerIcon.SCHEMA);
        VBox.setVgrow(workspace, Priority.ALWAYS);
        var toolbar = menu.createToolbar(workspace.shortcut, inspector.shortcut, statistics);
        root.getChildren().addAll(menu, toolbar, workspace, dashboard.statusBar());
        FileDrop.install(root, renderer::openLocalFile);
    }

    /** Keep the same controls and divider position across collapse/expand cycles. */
    private static final class Dock extends BorderPane {
        private final SplitPane split = new SplitPane();
        private final BorderPane panel = new BorderPane();
        private final ToggleButton shortcut = new ToggleButton();
        private final Button toggle = new Button();
        private final BorderPane heading = new BorderPane();
        private final Side side;
        private final String name;
        private double position;
        private ToggleButton active = shortcut;
        private String activeName;

        Dock(Node content, Node tool, String name, Side side, double position, ViewerIcon icon) {
            this.side = side;
            this.name = name;
            this.activeName = name;
            this.position = position;
            shortcut.setSelected(side != Side.RIGHT);
            split.getItems().add(content);
            setCenter(split);
            panel.setCenter(tool);
            panel.setMinSize(224, 0);
            heading.setRight(toggle);
            heading.setLeft(new Label(name, icon.create()));
            heading.getStyleClass().add("heading");
            shortcut.setGraphic(icon.create());
            shortcut.setAccessibleText("Toggle " + name);
            shortcut.selectedProperty().addListener((observable, old, selected) -> update());
            shortcut.visibleProperty().bind(tool.visibleProperty());
            shortcut.managedProperty().bind(shortcut.visibleProperty());
            toggle.setOnAction(event -> active.fire());
            shortcut.visibleProperty().addListener((observable, old, visible) -> update());
            update();
        }

        ToggleButton addStatistics(StatisticsPane statistics) {
            Node inspector = panel.getCenter();
            Node inspectorTitle = heading.getLeft();
            var button = new ToggleButton("Statistics", ViewerIcon.STATISTICS.create());
            button.setId("statistics-toggle");
            button.setTooltip(new Tooltip("Column Statistics"));
            button.visibleProperty().bind(statistics.visibleProperty());
            button.managedProperty().bind(button.visibleProperty());
            button.visibleProperty().addListener((o, old, visible) -> {
                if (!visible) button.setSelected(false);
            });
            shortcut.selectedProperty().addListener((o, old, selected) -> {
                if (selected) button.setSelected(false);
            });
            button.selectedProperty().addListener((o, old, selected) -> {
                if (selected) shortcut.setSelected(false);
                active = selected ? button : shortcut;
                activeName = selected ? "Column Statistics" : name;
                panel.setCenter(selected ? statistics : inspector);
                panel.setMinWidth(selected ? 270 : 224);
                heading.setLeft(selected ? new Label(activeName, ViewerIcon.STATISTICS.create()) : inspectorTitle);
                statistics.expand(selected);
                update();
            });
            return button;
        }

        private void update() {
            if (split.getItems().contains(panel)) {
                position = split.getDividerPositions()[0];
                split.getItems().remove(panel);
            }
            setLeft(null);
            setRight(null);
            if (!active.isVisible()) return;

            boolean expanded = active.isSelected();
            if (expanded) {
                heading.setRight(toggle);
                panel.setTop(heading);
                split.getItems().add(side == Side.LEFT ? 0 : 1, panel);
                split.setDividerPosition(0, position);
            } else {
                heading.setRight(null);
                if (side == Side.LEFT) setLeft(toggle);
                else setRight(toggle);
            }
            ViewerIcon arrow = switch (side) {
                case LEFT -> expanded ? ViewerIcon.LEFT : ViewerIcon.RIGHT;
                case RIGHT -> expanded ? ViewerIcon.RIGHT : ViewerIcon.LEFT;
                default -> throw new IllegalStateException("Unsupported dock side " + side);
            };
            toggle.setGraphic(arrow.create());
            String action = (expanded ? "Collapse " : "Expand ") + activeName;
            active.setTooltip(new Tooltip(action));
            toggle.setAccessibleText(action);
            toggle.setTooltip(new Tooltip(action));
        }
    }
}
