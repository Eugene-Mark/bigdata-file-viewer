package org.eugene.ui;

import javafx.geometry.Orientation;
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
import org.eugene.config.Config;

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

        CustomizedMenuBar menu = new CustomizedMenuBar(stage, renderer);
        Dock analytics = Config.getInstance().enableAnalytics()
                ? new Dock(grid, dashboard.analysis(), "Analytics", Orientation.VERTICAL, .68) : null;
        Dock workspace = new Dock(analytics == null ? grid : analytics, dashboard.schema(),
                "Schema", Orientation.HORIZONTAL, .26);
        VBox.setVgrow(workspace, Priority.ALWAYS);
        var toolbar = menu.createToolbar(workspace.shortcut, analytics == null ? null : analytics.shortcut);
        root.getChildren().addAll(menu, toolbar, workspace, dashboard.statusBar());
    }

    /** Keep the same controls and divider position across collapse/expand cycles. */
    private static final class Dock extends BorderPane {
        private final SplitPane split = new SplitPane();
        private final BorderPane panel = new BorderPane();
        private final ToggleButton shortcut = new ToggleButton();
        private final Button toggle = new Button();
        private final boolean left;
        private double position;

        Dock(Node content, Node tool, String name, Orientation orientation, double position) {
            left = orientation == Orientation.HORIZONTAL;
            this.position = position;
            split.setOrientation(orientation);
            split.getItems().add(content);
            setCenter(split);
            panel.setCenter(tool);
            panel.setMinSize(left ? 224 : 0, left ? 0 : 110);
            BorderPane heading = new BorderPane();
            ViewerIcon icon = left ? ViewerIcon.SCHEMA : ViewerIcon.ANALYTICS;
            shortcut.setGraphic(icon.create());
            shortcut.setAccessibleText("Toggle " + name);
            shortcut.setOnAction(event -> toggle.fire());
            heading.setLeft(new Label(name, icon.create()));
            heading.setRight(toggle);
            heading.getStyleClass().add("heading");
            panel.setTop(heading);
            toggle.setOnAction(event -> {
                if (split.getItems().size() == 1) {
                    expand(name, heading);
                } else {
                    this.position = split.getDividerPositions()[0];
                    split.getItems().remove(panel);
                    if (left) {
                        heading.setRight(null);
                        setLeft(toggle);
                    } else {
                        panel.setTop(null);
                        setBottom(heading);
                    }
                    updateArrow(name, false);
                }
            });
            expand(name, heading);
        }

        private void expand(String name, BorderPane heading) {
            if (left) {
                setLeft(null);
                heading.setRight(toggle);
            } else {
                setBottom(null);
                panel.setTop(heading);
            }
            split.getItems().add(left ? 0 : 1, panel);
            split.setDividerPosition(0, position);
            updateArrow(name, true);
        }

        private void updateArrow(String name, boolean expanded) {
            ViewerIcon arrow = left ? (expanded ? ViewerIcon.LEFT : ViewerIcon.RIGHT)
                    : (expanded ? ViewerIcon.DOWN : ViewerIcon.UP);
            toggle.setGraphic(arrow.create());
            String action = (expanded ? "Collapse " : "Expand ") + name;
            shortcut.setSelected(expanded);
            shortcut.setTooltip(new Tooltip(action));
            toggle.setAccessibleText(action);
            toggle.setTooltip(new Tooltip(action));
        }
    }
}
