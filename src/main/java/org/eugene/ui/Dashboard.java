package org.eugene.ui;

import org.eugene.controller.ViewerRows;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Stage;
import org.apache.hadoop.fs.Path;
import org.eugene.model.TableMeta;

import java.io.File;
import java.util.Locale;

public class Dashboard {
    private final Stage stage;
    private final Label summary = new Label("Ready");
    private final SchemaExplorer schema;
    private final ParquetInspector inspector = new ParquetInspector();

    public Dashboard(Stage stage, Table table) {
        this.stage = stage;
        schema = new SchemaExplorer(table::highlightColumn);
        table.setOnColumnsChanged(() -> {
            if (schema.getParent() != null) schema.updateHighlight();
        });
    }

    Node inspector() { return inspector; }
    SchemaExplorer schema() { return schema; }

    Node statusBar() {
        summary.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(summary, Priority.ALWAYS);
        HBox bar = new HBox(12, summary);
        bar.getStyleClass().add("status-bar");
        return bar;
    }

    public void clear() {
        inspector.load(null);
        schema.clear();
        stage.setTitle("Bigdata File Viewer");
        summary.setTooltip(null);
        summary.setText("Ready");
    }

    public void refresh(String json, String path, TableMeta meta, ViewerRows input) {
        var dataset = input.dataset();
        schema.load(json, input.supportsTypedExport() ? input : null);
        if (dataset != null) {
            inspector.loadDataset(dataset);
            stage.setTitle(dataset.name() + " — Parquet Dataset — Bigdata File Viewer");
            String skipped = dataset.skipped().isEmpty() ? "" : "Incomplete · " + dataset.skipped().size() + " skipped    |    ";
            summary.setText(skipped + String.format(Locale.US,
                    "Parquet Dataset    |    %,d files    |    %,d rows    |    %,d columns    |    %s",
                    dataset.parts().size(), dataset.size(), meta.getColumn(), ParquetInspector.sizeOf(dataset.bytes())));
            summary.setTooltip(new Tooltip(dataset.root().toString()));
            return;
        }
        long rows = meta.getRow();
        inspector.load(meta.getParquetLayout());
        Path source = new Path(path);
        stage.setTitle(source.getName() + " — Bigdata File Viewer");
        summary.setTooltip(new Tooltip(path));
        String lower = path.toLowerCase(Locale.ROOT);
        String format = lower.endsWith("orc") ? "ORC" : lower.endsWith("avro") ? "Avro" : "Parquet";
        summary.setText(String.format(Locale.US, "%s    |    %,d rows    |    %,d columns%s",
                format, rows, meta.getColumn(), localSize(source)));
    }

    static String localSize(Path source) {
        var uri = source.toUri();
        if (uri.getAuthority() != null || (uri.getScheme() != null && !"file".equals(uri.getScheme()))) {
            return "";
        }
        if (uri.getPath() == null) return "";
        File local = new File(uri.getPath());
        if (!local.isFile()) return "";
        long bytes = local.length();
        return bytes < 1000 ? "    |    " + bytes + " B"
                : String.format(Locale.US, "    |    %,.1f %s",
                        bytes < 1000000 ? bytes / 1000d : bytes / 1000000d,
                        bytes < 1000000 ? "KB" : "MB");
    }
}
