package org.eugene.ui;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.apache.hadoop.fs.Path;
import org.eugene.controller.Renderer;
import org.eugene.util.CSVWriter;

import java.io.File;
import javafx.concurrent.Task;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class CustomizedMenuBar extends MenuBar {
    private final MenuItem localFileSystemItem = new MenuItem("Local File System");
    private final RadioMenuItem light = new RadioMenuItem("Light");
    private final RadioMenuItem dark = new RadioMenuItem("Dark");
    private final MenuItem subCSV;
    private final TextField textField;
    private final Button goButton;
    private final MenuItem selectPropertiesMenuItem;
    private final TextField csvDelimiterField = new TextField();
    private final Button setDelimiterButton;

    public CustomizedMenuBar(Stage stage, Renderer renderer){
        //File menu
        Menu file = new Menu();
        file.setText("File");
        Menu open = new Menu("Open");
        localFileSystemItem.setOnAction(event -> {
            boolean status = renderer.loadAndShow();
            if (status){
                enableAll();
            }
        });

        MenuItem HDFSItem = new MenuItem("HDFS");
        SetHDFSDialog setHDFSDialog = new SetHDFSDialog();
        HDFSItem.setOnAction(event -> {
            boolean status = false;
            setHDFSDialog.init(stage, renderer);
            Optional<String> result = setHDFSDialog.getDialog().showAndWait();
            if(result.isPresent()){
                Path path = new Path(result.get());
                status = renderer.loadAndShow(path);
            }
            if (status){
                enableAll();
            }
        });

        MenuItem AWSItem = new MenuItem("AWS");
        SetAWSDialog setAWSDialog = new SetAWSDialog();
        AWSItem.setOnAction(event -> {
            boolean status = false;
            setAWSDialog.init(stage, renderer);
            Optional<Map<String, String>> result = setAWSDialog.getDialog().showAndWait();
            if(result.isPresent()){
                status = renderer.loadAndShow(result.get());
            }
            if (status){
                enableAll();
            }
        });

        open.getItems().add(localFileSystemItem);
        open.getItems().add(HDFSItem);
        open.getItems().add(AWSItem);

        Menu saveas= new Menu("Save as...");
        subCSV = new MenuItem("CSV");
        saveas.getItems().add(subCSV);
        subCSV.setOnAction( event -> {
            FileChooser fileChooser = new FileChooser();
            fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
            File csvFile = fileChooser.showSaveDialog(stage);
            if (csvFile == null) return;
            if (!csvFile.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
                csvFile = new File(csvFile.getAbsolutePath() + ".csv");
                if (csvFile.exists() && new Alert(Alert.AlertType.CONFIRMATION,
                        "Replace " + csvFile + "?").showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
            }
            var destination = csvFile.toPath();
            var source = renderer.rows();
            var columns = renderer.columns();
            String delimiter = csvDelimiterField.getText();
            FileProgress.run(stage, "Export CSV", new Task<Void>() {
                @Override protected Void call() throws Exception {
                    CSVWriter.write(destination, columns, source, delimiter,
                            count -> updateProgress(count, Math.max(1, source.size())));
                    return null;
                }
            });
        });
        MenuItem close = new MenuItem("Close");
        close.setOnAction(event -> {
            stage.close();
        });
        file.getItems().add(open);
        file.getItems().add(saveas);
        file.getItems().add(close);

        //View menu
        Menu view = new Menu();
        view.setText("View");
        CustomMenuItem pageRowNumItem = new CustomMenuItem();
        Label label = new Label("  Maximum Row Number per Page");
        label.setPadding(new Insets(5,0,5,0));
        textField = new TextField();
        textField.setText(String.valueOf(Constants.MAX_ROW_NUM));
        goButton = new Button("Go");
        goButton.setOnAction(event -> {
            try {
                int pageRowNum = Integer.parseInt(textField.getText());
                if (pageRowNum <= 0){
                    Notifier.error("Positive Integer required");
                    textField.clear();
                    return;
                }
                Constants.MAX_ROW_NUM = pageRowNum;
                renderer.refreshTable();
            }catch(Exception e){
                Notifier.error("Positive Integer required");
                textField.clear();
                return;
            }
        });
        HBox hbox = new HBox(textField, goButton);
        VBox vbox = new VBox(label, hbox);
        pageRowNumItem.setContent(vbox);
        view.getItems().addAll(appearance(stage), new SeparatorMenuItem(), pageRowNumItem);

        selectPropertiesMenuItem = new MenuItem();
        selectPropertiesMenuItem.setText("Add/Remove Properties");
        SelectPropertyDialog selectPropertyDialog = new SelectPropertyDialog();
        selectPropertiesMenuItem.setOnAction(event -> {
            selectPropertyDialog.init(stage, renderer);
            Optional<List<String>> result = selectPropertyDialog.getDialog().showAndWait();
            result.ifPresent(renderer::refreshTable);
        });
        view.getItems().add(selectPropertiesMenuItem);

        this.getMenus().add(file);
        this.getMenus().add(view);

        //Settings menu
        Menu settings = new Menu();
        settings.setText("Settings");
        CustomMenuItem csvDelimiterItem = new CustomMenuItem();
        Label delimiterLabel = new Label("  Output CSV's delimiter");
        delimiterLabel.setPadding(new Insets(5,0,5,0));
        csvDelimiterField.setText(",");
        setDelimiterButton = new Button("Set");
        setDelimiterButton.setOnAction(event -> {
            if (csvDelimiterField.getText().isEmpty()) {
                Notifier.error("No delimiter provided, comma is used by default");
                csvDelimiterField.setText(",");
            }
        });
        HBox settingsHBox = new HBox(csvDelimiterField, setDelimiterButton);
        VBox settingsVBox = new VBox(delimiterLabel, settingsHBox);
        csvDelimiterItem.setContent(settingsVBox);
        settings.getItems().add(csvDelimiterItem);
        this.getMenus().add(settings);

        //About menu
        Menu about = new Menu();
        about.setText("About");
        MenuItem aboutItem = new MenuItem();
        aboutItem.setText("About");
        aboutItem.setOnAction(event -> {
            AboutDialog aboutDialog = new AboutDialog();
            aboutDialog.init();
            aboutDialog.getDialog().show();
        });
        about.getItems().add(aboutItem);
        this.getMenus().add(about);

        disableAll();
    }

    private Menu appearance(Stage stage) {
        Menu appearance = new Menu("Appearance");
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

    HBox createToolbar(ToggleButton schema, ToggleButton inspector, ToggleButton analytics) {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(5,
                shortcut("Open", "Open local file", ViewerIcon.OPEN, localFileSystemItem),
                shortcut("Export CSV", "Export CSV", ViewerIcon.EXPORT, subCSV),
                new Separator(Orientation.VERTICAL),
                shortcut("Columns", "Select columns", ViewerIcon.COLUMNS, selectPropertiesMenuItem),
                spacer, schema, inspector);
        bar.getStyleClass().add("viewer-toolbar");
        if (analytics != null) bar.getChildren().add(analytics);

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

    private void disableAll(){
        subCSV.setDisable(true);
        textField.setDisable(true);
        goButton.setDisable(true);
        csvDelimiterField.setDisable(true);
        setDelimiterButton.setDisable(true);
        selectPropertiesMenuItem.setDisable(true);
    }

    private void enableAll(){
        subCSV.setDisable(false);
        textField.setDisable(false);
        goButton.setDisable(false);
        csvDelimiterField.setDisable(false);
        setDelimiterButton.setDisable(false);
        selectPropertiesMenuItem.setDisable(false);
    }
}
