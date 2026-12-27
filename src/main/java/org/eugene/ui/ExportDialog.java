package org.eugene.ui;

import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.eugene.controller.Renderer;
import org.eugene.util.RowExporter;
import org.eugene.util.RowExporter.Format;
import org.eugene.util.RowExporter.Options;

import java.io.File;
import java.util.List;
import java.util.Locale;

final class ExportDialog {
    private ExportDialog() {}

    static void show(Stage stage, Renderer renderer, Table table, String delimiter) {
        var source = renderer.rows();
        var columns = renderer.columns();
        var options = choose(stage, source.supportsTypedExport(), source.size(), columns,
                table.displayedPage(), table.visibleColumns(), delimiter);
        if (options == null) return;
        var format = options.format();
        var chooser = new FileChooser();
        chooser.setTitle("Export " + format.label);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(format.label, "*" + format.extension));
        File file = chooser.showSaveDialog(stage);
        if (file == null) return;
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith(format.extension)) {
            file = new File(file.getAbsolutePath() + format.extension);
            if (file.exists() && new Alert(Alert.AlertType.CONFIRMATION,
                    "Replace " + file + "?").showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        }
        var target = file.toPath();
        FileProgress.run(stage, "Export " + format.label, new Task<Void>() {
            @Override protected Void call() throws Exception {
                RowExporter.write(target, source, columns, options,
                        n -> updateProgress(n, Math.max(1, options.count())));
                return null;
            }
        });
    }

    // Snapshot the displayed rows before opening the dialog, even if another page is loading.
    static Options choose(Stage stage, boolean typed, long size, List<String> columns,
                          Table.Page page, List<String> visible, String delimiter) {
        var dialog = new Dialog<Options>();
        dialog.initOwner(stage);
        dialog.setTitle("Export data");
        var pane = dialog.getDialogPane();
        pane.getStyleClass().add("export-dialog");
        pane.getStylesheets().addAll(stage.getScene().getStylesheets());
        var dark = PseudoClass.getPseudoClass("dark");
        pane.pseudoClassStateChanged(dark, stage.getScene().getRoot().getPseudoClassStates().contains(dark));

        var format = new ComboBox<Format>();
        format.getItems().add(Format.CSV);
        if (typed) format.getItems().addAll(Format.JSON, Format.JSONL, Format.XLSX);
        format.setValue(Format.CSV);
        var rows = new ComboBox<String>();
        rows.getItems().add(String.format(Locale.US, "All rows (%,d)", size));
        if (page.to() > page.from()) {
            rows.getItems().add(String.format(Locale.US, "Current page (%,d–%,d)", page.from() + 1, page.to()));
        }
        rows.getSelectionModel().selectFirst();
        var fields = new ComboBox<String>();
        fields.getItems().add("All columns (" + columns.size() + ")");
        if (!visible.isEmpty()) fields.getItems().add("Visible columns (" + visible.size() + ")");
        fields.getSelectionModel().selectFirst();

        var separator = new TextField(delimiter);
        var header = new CheckBox("Include header");
        header.setSelected(true);
        separator.setPrefColumnCount(4);
        var csv = new HBox(16, separator, header);
        csv.setAlignment(Pos.CENTER_LEFT);
        var pretty = new CheckBox("Pretty-print JSON");
        var lines = new Label("One JSON object per line");
        lines.getStyleClass().add("format-hint");
        csv.visibleProperty().bind(format.valueProperty().isEqualTo(Format.CSV));
        pretty.visibleProperty().bind(format.valueProperty().isEqualTo(Format.JSON));
        lines.visibleProperty().bind(format.valueProperty().isEqualTo(Format.JSONL));

        // Keep the action buttons in place when switching formats.
        var sheets = new Label();
        sheets.getStyleClass().add("format-hint");
        sheets.visibleProperty().bind(format.valueProperty().isEqualTo(Format.XLSX));
        sheets.textProperty().bind(Bindings.createStringBinding(() -> {
            long count = rows.getSelectionModel().getSelectedIndex() == 1 ? page.to() - page.from() : size;
            long total = RowExporter.excelSheets(count);
            return total == 1 ? "1 sheet with a frozen header"
                    : String.format(Locale.US, "%,d sheets. Consider CSV or JSONL.", total);
        }, rows.valueProperty()));
        var options = new StackPane(csv, pretty, lines, sheets);
        options.setAlignment(Pos.CENTER_LEFT);
        var optionLabel = new Label();
        optionLabel.textProperty().bind(Bindings.when(csv.visibleProperty()).then("Delimiter").otherwise("Layout"));
        separator.setAccessibleText("Delimiter");

        var form = new GridPane();
        form.setHgap(24);
        form.setVgap(12);
        form.addRow(0, new Label("Format"), format);
        form.addRow(1, new Label("Rows"), rows);
        form.addRow(2, new Label("Columns"), fields);
        form.addRow(3, optionLabel, options);
        format.setAccessibleText("Format");
        rows.setAccessibleText("Rows");
        fields.setAccessibleText("Columns");
        for (var combo : List.of(format, rows, fields)) combo.setPrefWidth(282);
        pane.setContent(form);
        var save = new ButtonType("Save as…", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(save, ButtonType.CANCEL);
        pane.lookupButton(save).disableProperty().bind(csv.visibleProperty().and(separator.textProperty().isEmpty()));
        dialog.setResultConverter(button -> {
            if (button != save) return null;
            boolean current = rows.getSelectionModel().getSelectedIndex() == 1;
            return new Options(format.getValue(), current ? page.from() : 0,
                    current ? page.to() - page.from() : size,
                    fields.getSelectionModel().getSelectedIndex() == 1 ? visible : columns,
                    separator.getText(), header.isSelected(), pretty.isSelected());
        });
        return dialog.showAndWait().orElse(null);
    }
}
