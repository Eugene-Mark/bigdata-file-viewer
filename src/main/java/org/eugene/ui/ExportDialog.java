package org.eugene.ui;

import org.eugene.core.parquet.ParquetCompression;
import javafx.concurrent.Task;
import java.util.prefs.Preferences;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.eugene.controller.Renderer;
import org.eugene.controller.ExportRows;
import org.eugene.core.parquet.filter.FilteredRows;
import org.eugene.util.RowExporter;
import org.eugene.util.RowExporter.Format;
import org.eugene.util.RowExporter.Options;

import java.io.File;
import java.util.List;
import java.util.Locale;

final class ExportDialog {
    private ExportDialog() {}

    static void show(Stage stage, Renderer renderer, Table table) {
        var preferences = Preferences.userNodeForPackage(Main.class);
        String delimiter = preferences.get("csvDelimiter", ",");
        var fileRows = renderer.rows();
        var columns = renderer.columns();
        var filter = table.exportFilter();
        ExportRows source = filter == null ? fileRows : new FilteredRows(fileRows, filter, columns);
        var visible = table.visibleColumns();
        var fields = columns;
        if (fileRows.dataset() != null && !visible.contains(fileRows.dataset().sourceColumn())) {
            fields = columns.stream().filter(name -> !name.equals(fileRows.dataset().sourceColumn())).toList();
        }
        var options = choose(stage, fileRows.supportsTypedExport(),
                filter != null && !filter.expression().isEmpty(), source.size(), fields,
                table.displayedPage(), visible, delimiter);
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
        Boolean saved = FileProgress.run(stage, "Export " + format.label, new Task<Boolean>() {
            @Override protected Boolean call() throws Exception {
                RowExporter.write(target, source, columns, options,
                        n -> updateProgress(n, Math.max(1, options.count())));
                return true;
            }
        }, source::cancel);
        if (Boolean.TRUE.equals(saved) && format == Format.CSV
                && options.delimiter().length() <= Preferences.MAX_VALUE_LENGTH) {
            preferences.put("csvDelimiter", options.delimiter());
        }
    }

    // Snapshot the displayed rows before opening the dialog, even if another page is loading.
    static Options choose(Stage stage, boolean typed, boolean filtered, long size, List<String> columns,
                          Table.Page page, List<String> visible, String delimiter) {
        var dialog = new ViewerDialog<Options>(stage, filtered ? "Export filtered results" : "Export data");
        var pane = dialog.getDialogPane();

        var format = new ComboBox<Format>();
        format.getItems().add(Format.CSV);
        if (typed) format.getItems().addAll(Format.JSON, Format.JSONL, Format.XLSX, Format.PARQUET);
        format.setValue(Format.CSV);
        var rows = new ComboBox<String>();
        rows.getItems().add(String.format(Locale.US, filtered ? "All matches (%,d)" : "All rows (%,d)", size));
        if (page.to() > page.from()) {
            rows.getItems().add(String.format(Locale.US, "Current page (%,d–%,d)", page.from() + 1, page.to()));
        }
        rows.getSelectionModel().selectFirst();
        var fields = new ComboBox<String>();
        fields.getItems().add("All columns (" + columns.size() + ")");
        if (!visible.isEmpty() && !visible.equals(columns)) {
            fields.getItems().add("Selected columns (" + visible.size() + ")");
        }
        fields.setDisable(fields.getItems().size() == 1);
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
        var parquet = new ComboBox<ParquetCompression>();
        parquet.getItems().setAll(ParquetCompression.values());
        parquet.setValue(ParquetCompression.SNAPPY);
        parquet.setAccessibleText("Compression");
        parquet.visibleProperty().bind(format.valueProperty().isEqualTo(Format.PARQUET));
        var options = new StackPane(csv, pretty, lines, sheets, parquet);
        options.setAlignment(Pos.CENTER_LEFT);
        // Reserve the widest label before the dialog is sized, including while CSV is selected.
        var compression = new Label("Compression");
        compression.visibleProperty().bind(parquet.visibleProperty());
        var layout = new Label("Layout");
        layout.visibleProperty().bind(csv.visibleProperty().or(parquet.visibleProperty()).not());
        var delimiterLabel = new Label("Delimiter");
        delimiterLabel.visibleProperty().bind(csv.visibleProperty());
        var optionLabel = new StackPane(delimiterLabel, layout, compression);
        optionLabel.setAlignment(Pos.CENTER_LEFT);
        optionLabel.setMinWidth(StackPane.USE_PREF_SIZE);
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
        for (var combo : List.of(format, rows, fields, parquet)) combo.setPrefWidth(282);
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
                    separator.getText(), header.isSelected(), pretty.isSelected(), parquet.getValue());
        });
        return dialog.showAndWait().orElse(null);
    }
}
