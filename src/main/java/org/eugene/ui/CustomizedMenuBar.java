package org.eugene.ui;

import javafx.geometry.Orientation;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.apache.commons.lang3.SystemUtils;
import org.apache.hadoop.fs.Path;
import org.eugene.controller.Renderer;
import org.eugene.persistent.VirtualDB;

import java.util.List;

import static javafx.scene.input.KeyCombination.*;

public class CustomizedMenuBar extends MenuBar {
    private final RadioMenuItem light = new RadioMenuItem("Light");
    private final RadioMenuItem dark = new RadioMenuItem("Dark");
    private final Menu view = new Menu("View");
    private final Menu themeMenu;
    private final MenuItem open;
    private final MenuItem folder;
    private final ToggleButton files;
    private final MenuItem export;
    private final MenuItem columns;

    CustomizedMenuBar(Stage stage, Renderer renderer, Table table, FolderExplorer explorer) {
        files = explorer.toggle;
        open = action("Open File…", () -> {
            if (renderer.loadAndShow()) explorer.close();
        }, KeyCode.O);
        folder = action("Open Folder…", explorer::choose);
        var closeFolder = action("Close Folder", explorer::close);
        closeFolder.disableProperty().bind(files.visibleProperty().not());
        Menu remote = new Menu("Open Remote");
        remote.getItems().addAll(action("HDFS…", () -> {
            var dialog = new SetHDFSDialog();
            dialog.init(stage, renderer);
            dialog.getDialog().showAndWait().map(Path::new).ifPresent(path -> {
                if (renderer.loadAndShow(path)) explorer.close();
            });
        }), action("S3-Compatible Storage…", () ->
                SetAWSDialog.show(stage).ifPresent(request -> {
                    if (renderer.openS3(request)) explorer.close();
                })));
        export = action("Export…", () -> ExportDialog.show(stage, renderer, table), KeyCode.E);
        var close = action("Close File", () -> {
            renderer.closeFile();
            explorer.clearActive();
        }, KeyCode.W);
        var exit = action("Exit", stage::close, KeyCode.Q);
        if (SystemUtils.IS_OS_WINDOWS) exit.setAccelerator(new KeyCodeCombination(KeyCode.F4, ALT_DOWN));
        Menu file = new Menu("File");
        file.getItems().addAll(open, folder, remote, new SeparatorMenuItem(), export, close, closeFolder,
                new SeparatorMenuItem(), exit);

        columns = action("Select Columns…", () -> ColumnDialog.show(stage,
                VirtualDB.getInstance().getCommonData().getColumnToType(), table.visibleColumns())
                .ifPresent(table::selectColumns));
        columns.setAccelerator(new KeyCodeCombination(KeyCode.C, SHORTCUT_DOWN, SHIFT_DOWN));
        var pageSize = action("Rows per Page…", () -> table.choosePageSize(stage));
        var noFile = table.noFile();
        for (var item : List.of(close, columns)) item.disableProperty().bind(noFile);
        export.disableProperty().bind(table.exportBlocked());
        pageSize.disableProperty().bind(table.noUnfilteredFile());
        view.getItems().addAll(columns, pageSize);
        themeMenu = appearance(stage);

        Menu help = new Menu("Help");
        String repo = "https://github.com/Eugene-Mark/bigdata-file-viewer";
        help.getItems().addAll(link("Documentation", "https://eugene-mark.github.io/bigdata-file-viewer/guide/"),
                link("Project Website", "https://eugene-mark.github.io/bigdata-file-viewer/"),
                link("GitHub Repository", repo), link("Report an Issue", repo + "/issues/new"),
                new SeparatorMenuItem(), action("About Bigdata File Viewer", () -> AboutDialog.show(stage)));
        getMenus().addAll(file, view, help);
    }

    private static MenuItem action(String text, Runnable run) {
        var item = new MenuItem(text);
        item.setOnAction(event -> run.run());
        return item;
    }

    private static MenuItem action(String text, Runnable run, KeyCode key) {
        var item = action(text, run);
        item.setAccelerator(new KeyCodeCombination(key, SHORTCUT_DOWN));
        return item;
    }

    private static MenuItem link(String text, String url) {
        return action(text, () -> AboutDialog.browse(url));
    }

    private static CheckMenuItem panel(String name, ToggleButton button) {
        var item = new CheckMenuItem(name);
        item.selectedProperty().bindBidirectional(button.selectedProperty());
        item.disableProperty().bind(button.visibleProperty().not());
        return item;
    }

    private Menu appearance(Stage stage) {
        Menu appearance = new Menu("Theme");
        ToggleGroup group = new ToggleGroup();
        var preferences = java.util.prefs.Preferences.userNodeForPackage(Main.class);
        var root = stage.getScene().getRoot();
        boolean darkEnabled = preferences.getBoolean("dark", false);
        var darkMode = javafx.css.PseudoClass.getPseudoClass("dark");
        root.pseudoClassStateChanged(darkMode, darkEnabled);
        for (RadioMenuItem item : List.of(light, dark)) {
            boolean useDark = item == dark;
            item.setToggleGroup(group);
            item.setSelected(darkEnabled == useDark);
            item.setOnAction(event -> {
                item.setSelected(true);
                root.pseudoClassStateChanged(darkMode, useDark);
                preferences.putBoolean("dark", useDark);
            });
            appearance.getItems().add(item);
        }
        return appearance;
    }

    HBox createToolbar(ToggleButton schema, ToggleButton inspector, ToggleButton statistics) {
        view.getItems().addAll(new SeparatorMenuItem(), panel("File Explorer", files),
                panel("Schema Explorer", schema),
                panel("Parquet Inspector", inspector), panel("Column Statistics", statistics));
        view.getItems().addAll(new SeparatorMenuItem(), themeMenu);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(5,
                files,
                shortcut("Open File", "Open local file", ViewerIcon.OPEN, open),
                shortcut("Open Folder", "Open folder", ViewerIcon.FOLDER, folder),
                shortcut("Export", "Export data", ViewerIcon.EXPORT, export),
                new Separator(Orientation.VERTICAL),
                shortcut("Select Columns", "Select columns", ViewerIcon.COLUMNS, columns),
                spacer, schema, inspector, statistics);
        bar.getStyleClass().add("viewer-toolbar");
        var display = javafx.beans.binding.Bindings.when(bar.widthProperty().lessThan(1080))
                .then(ContentDisplay.GRAPHIC_ONLY).otherwise(ContentDisplay.LEFT);
        var compact = javafx.beans.binding.Bindings.when(bar.widthProperty().lessThan(740))
                .then(ContentDisplay.GRAPHIC_ONLY).otherwise(ContentDisplay.LEFT);
        for (var node : bar.getChildren()) {
            if (node instanceof Button button) button.contentDisplayProperty().bind(compact);
        }
        for (var tool : List.of(files, schema, inspector, statistics)) {
            tool.contentDisplayProperty().bind(display);
        }

        Button theme = new Button();
        theme.setOnAction(event -> (dark.isSelected() ? light : dark).fire());
        dark.selectedProperty().addListener((observable, old, selected) -> updateThemeButton(theme));
        updateThemeButton(theme);
        bar.getChildren().addAll(new Separator(Orientation.VERTICAL), theme);
        return bar;
    }

    private void updateThemeButton(Button button) {
        String action = dark.isSelected() ? "Switch to light mode" : "Switch to dark mode";
        button.setGraphic((dark.isSelected() ? ViewerIcon.SUN : ViewerIcon.MOON).create());
        button.setAccessibleText(action);
        button.setTooltip(new Tooltip(action));
    }

    private static Button shortcut(String label, String description, ViewerIcon icon, MenuItem item) {
        Button button = new Button(label, icon.create());
        button.setAccessibleText(description);
        button.setTooltip(new Tooltip(description));
        button.disableProperty().bind(item.disableProperty());
        button.setOnAction(event -> item.fire());
        return button;
    }
}
