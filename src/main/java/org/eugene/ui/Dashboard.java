package org.eugene.ui;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import javafx.scene.Node;
import javafx.scene.chart.PieChart;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.apache.hadoop.fs.Path;
import org.eugene.config.Config;
import org.eugene.persistent.SqlliteWrapper;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class Dashboard {
    private final Label file = new Label("Bigdata File Viewer", ViewerIcon.FILE.create());
    private final Label summary = new Label("Ready");
    private final TextArea schema = new TextArea();
    private final StackPane analysis = new StackPane();
    private int rows;

    public Dashboard(Stage stage) {
        analysis.getChildren().add(new Label("Open a file and select a cell to analyze its column"));
        schema.setEditable(false);
        schema.setAccessibleText("JSON schema");
        schema.setPromptText("Open a file to view its schema");
        schema.getStyleClass().add("schema");
        file.getStyleClass().add("file-name");
        file.setMaxWidth(Double.MAX_VALUE);
        file.setMinWidth(0);
        analysis.setMinSize(0, 0);
    }

    Node fileHeader() { return file; }
    Node schema() { return schema; }
    Node analysis() { return analysis; }

    Node statusBar() {
        summary.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(summary, Priority.ALWAYS);
        String mode = Config.getInstance().enableAnalytics() ? "Analytics mode" : "Viewer mode";
        HBox bar = new HBox(12, summary, new Label(mode));
        bar.getStyleClass().add("status-bar");
        return bar;
    }

    public void refresh(String json, String path, int rowNumber, int columnNumber, boolean init) {
        rows = rowNumber;
        Path source = new Path(path);
        file.setText(source.getName());
        file.setTooltip(new Tooltip(path));
        String lower = path.toLowerCase(Locale.ROOT);
        String format = lower.endsWith("orc") ? "ORC" : lower.endsWith("avro") ? "Avro" : "Parquet";
        summary.setText(String.format(Locale.US, "%s    |    %,d rows    |    %,d columns%s",
                format, rows, columnNumber, localSize(source)));
        schema.setText(new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping()
                .create().toJson(new JsonParser().parse(json)));
        schema.positionCaret(0);
        analysis.getChildren().setAll(new Label("Select a cell to analyze its column"));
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

    public void refreshAggregationPane(String column, Map<String, String> values) {
        HBox metrics = new HBox(16);
        for (String key : List.of(SqlliteWrapper.MIN, SqlliteWrapper.MAX, SqlliteWrapper.AVG, SqlliteWrapper.SUM)) {
            Label value = new Label(values.get(key));
            value.setTooltip(new Tooltip(value.getText()));
            value.getStyleClass().add("metric");
            VBox item = new VBox(6, new Label(key), value);
            item.setMinWidth(0);
            HBox.setHgrow(item, Priority.ALWAYS);
            metrics.getChildren().add(item);
        }
        VBox content = new VBox(14, new Label(column), metrics);
        content.getStyleClass().add("metrics");
        analysis.getChildren().setAll(content);
    }

    public void refreshProportionPane(String column, Map<String, Integer> counts) {
        PieChart chart = new PieChart();
        chart.setAnimated(false);
        chart.setTitle(column);
        chart.setMinSize(0, 0);
        chart.setLegendSide(javafx.geometry.Side.RIGHT);
        chart.setLabelsVisible(false);
        int remaining = rows;
        for (var entry : counts.entrySet()) {
            if (chart.getData().size() == 5) break;
            int count = entry.getValue();
            chart.getData().add(new PieChart.Data(entry.getKey() + " (" + count + ")", count));
            remaining -= count;
        }
        if (remaining > 0) chart.getData().add(new PieChart.Data("Others (" + remaining + ")", remaining));
        analysis.getChildren().setAll(chart);
    }
}
