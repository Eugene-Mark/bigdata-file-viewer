package org.eugene.ui;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.scene.layout.VBox;
import org.eugene.controller.ViewerRows;
import org.eugene.core.parquet.filter.ColumnDistribution;
import org.eugene.core.parquet.filter.ColumnStatistics;
import org.eugene.core.parquet.filter.FilterSession;
import org.eugene.core.parquet.filter.StatisticsSession;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static org.eugene.ui.StatisticsFormat.format;

/** Statistics follow the applied predicate, independently of the current page. */
final class StatisticsPane extends ScrollPane {
    private final StatisticsSession session = new StatisticsSession(Platform::runLater);
    private final ComboBox<String> field = new ComboBox<>();
    private final Label columnType = new Label();
    private final Label scope = new Label();
    private final VBox metrics = new VBox(12);
    private final Label distinctName = new Label();
    private final Label distinctValue = new Label();
    private final CheckBox millis = new CheckBox("View as Unix milliseconds (UTC)");
    private final Consumer<String> highlight;
    private final Consumer<String> filterBy;
    private ViewerRows source;
    private String predicate = "";
    private long count;
    private boolean expanded;
    private boolean pie;
    private final VBox deviation = new VBox();

    StatisticsPane(Consumer<String> highlight, Consumer<String> filterBy) {
        this.filterBy = filterBy;
        this.highlight = highlight;
        setVisible(false);
        setFitToWidth(true);
        setMinSize(0, 0);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        getStyleClass().add("statistics");
        field.setId("statistics-column");
        field.setAccessibleText("Column");
        field.setMaxWidth(Double.MAX_VALUE);
        field.setMinWidth(0);
        columnType.getStyleClass().add("statistics-type");
        columnType.setMaxWidth(112);
        field.setButtonCell(new ListCell<>() {
            @Override protected void updateItem(String name, boolean empty) {
                super.updateItem(name, empty);
                setText(empty ? null : name);
                setGraphic(empty || name == null ? null : columnType);
            }
        });
        field.getButtonCell().setContentDisplay(ContentDisplay.RIGHT);
        field.getButtonCell().setGraphicTextGap(10);
        field.valueProperty().addListener((o, before, after) -> {
            millis.setSelected(false);
            columnType.setText("");
            field.setTooltip(null);
            if (expanded && after != null) refresh();
        });
        distinctName.getStyleClass().add("statistics-caption");
        distinctName.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(distinctName, Priority.ALWAYS);
        scope.getStyleClass().add("statistics-scope");
        scope.setWrapText(true);
        var body = new VBox(13, field, scope, new Separator(), metrics);
        body.setMinWidth(0);
        body.getStyleClass().add("statistics-body");
        setContent(body);
    }

    void load(ViewerRows rows, List<String> columns) {
        session.cancel();
        source = null;
        columnType.setText("");
        field.setTooltip(null);
        field.getItems().setAll(columns);
        field.getSelectionModel().selectFirst();
        source = rows;
        predicate = "";
        count = rows == null ? 0 : rows.size();
        setVisible(rows != null && !columns.isEmpty());
        refresh();
    }

    void expand(boolean show) {
        expanded = show;
        refresh();
    }

    void select(String name) {
        if (source != null && !name.equals(field.getValue())) field.setValue(name);
    }

    void filter(FilterSession.Snapshot event) {
        // Changing order alone leaves the population and its statistics unchanged.
        if (event.sort() != null && event.expression().equals(predicate)) return;
        switch (event.state()) {
            case PREVIEWING, FAILED -> {
                predicate = null;
                scope.setTooltip(null);
                session.cancel();
                metrics.getChildren().clear();
                scope.setText(event.state() == FilterSession.State.FAILED
                        ? "Fix or clear the filter to see statistics." : event.sort() == null ? "Waiting for filter…" : "Waiting for sort…");
            }
            case READY, CANCELLED -> {
                if (event.expression().equals(predicate)) return;
                predicate = event.expression();
                count = predicate.isEmpty() ? source.size() : event.count();
                refresh();
            }
            default -> { }
        }
    }

    private void refresh() {
        session.cancel();
        metrics.getChildren().clear();
        String column = expanded && source != null ? field.getValue() : null;
        highlight.accept(column);
        if (column == null || predicate == null) return;
        setVvalue(0);
        scope.setText((predicate.isEmpty() ? "All rows" : "Filtered") + "  ·  " + number(count) + (count == 1 ? " row" : " rows"));
        scope.setTooltip(predicate.isEmpty() ? null : new Tooltip(predicate));
        if (count == 0) {
            message("No rows to analyze.");
            return;
        }
        var cancel = new Button("Cancel");
        cancel.setOnAction(e -> {
            session.cancel();
            retry("Calculation cancelled.");
        });
        metrics.getChildren().add(new HBox(10, new Label("Calculating…"), cancel));
        session.request(source, column, predicate, count, this::showResult,
                error -> retry("Could not calculate statistics. " + error.getMessage()));
    }

    private void retry(String text) {
        metrics.getChildren().clear();
        message(text);
        var retry = new Button("Retry");
        retry.setOnAction(e -> refresh());
        metrics.getChildren().add(retry);
    }

    private void showResult(ColumnStatistics stats) {
        metrics.getChildren().clear();
        columnType.setText(stats.type());
        field.setTooltip(new Tooltip(field.getValue() + "  " + stats.type()));
        title("Overview");
        metrics.getChildren().add(completeness(stats));
        if (stats.distinct() != null) {
            distinctName.setText(stats.approximate() ? "Distinct (est.)" : "Distinct");
            distinctValue.setText(number(stats.distinct()));
            metrics.getChildren().add(new HBox(10, distinctName, distinctValue));
        }
        if (stats.minimum() != null) {
            metrics.getChildren().add(new Separator());
            title(stats.mean() == null ? "Range" : "Numeric summary");
            if (stats.mean() == null) {
                metrics.getChildren().addAll(metricRow("Minimum", stats.minimum(), stats.minimum()),
                        metricRow("Maximum", stats.maximum(), stats.maximum()));
            } else {
                var range = pair(cell("Minimum", format(stats.minimum()), stats.minimum()),
                        cell("Maximum", format(stats.maximum()), stats.maximum()));
                var mean = cell("Mean", StatisticsFormat.mean(stats.mean()), stats.mean());
                var totals = pair(mean, cell("Sum", format(stats.sum()), stats.sum()));
                var panel = new VBox(15, range, totals, deviation);
                panel.getStyleClass().add("numeric-panel");
                metrics.getChildren().add(panel);
                deviation.getChildren().clear();
                deviation.setManaged(false);
            }
        }
        if (stats.present() == 0) message("All values are null.");
        else if (stats.distinct() == null) message("Only counts are available for this type.");
        else {
            metrics.getChildren().add(new Separator());
            if (stats.type().equals("BIGINT")) metrics.getChildren().add(millis);
            int offset = metrics.getChildren().size();
            millis.setOnAction(e -> loadCharts(stats, offset));
            loadCharts(stats, offset);
        }
    }

    private void loadCharts(ColumnStatistics stats, int offset) {
        var children = metrics.getChildren();
        children.remove(offset, children.size());
        var cancel = new Button("Cancel");
        var loading = new HBox(8, new Label("Loading distributions…"), cancel);
        children.add(loading);
        Consumer<String> retry = text -> {
            children.remove(loading);
            message(text);
            var button = new Button("Retry");
            button.setOnAction(e -> loadCharts(stats, offset));
            children.add(button);
        };
        cancel.setOnAction(e -> {
            session.cancel();
            retry.accept("Distributions cancelled.");
        });
        session.distribution(source, field.getValue(), predicate, stats, millis.isSelected(), result -> {
            children.remove(loading);
            showCharts(stats, result);
        }, error -> retry.accept("Could not load distributions. " + error.getMessage()));
    }

    private void showCharts(ColumnStatistics stats, ColumnDistribution result) {
        var children = metrics.getChildren();
        var buckets = result.buckets();
        if (!buckets.isEmpty()) {
            boolean numeric = result.numeric() != null;
            title(numeric ? "Value distribution" : result.chartTitle());
            var axis = new Label("Rows");
            axis.getStyleClass().add("statistics-caption");
            children.add(new VBox(4, axis, new DistributionPlot(buckets, stats, numeric,
                    entry -> filterBy.accept(QuickFilter.bucket(field.getValue(), stats.type(), entry)))));
        } else if (result.chartTitle() != null) {
            message(result.chartTitle());
        }
        var summary = result.numeric();
        if (summary != null) {
            var standardDeviation = cell("Standard deviation", StatisticsFormat.mean(summary.deviation()),
                    summary.deviation());
            Tooltip.install(standardDeviation, new Tooltip("Population standard deviation of all non-null values in scope."));
            deviation.getChildren().setAll(standardDeviation);
            deviation.setManaged(true);
            children.add(new Separator());
            title(summary.approximate() ? "Percentiles (est.)" : "Percentiles");
            var names = List.of("P25", "Median (P50)", "P75", "P95", "P99");
            var values = new VBox(8);
            for (int i = 0; i < names.size(); i++) {
                String value = summary.percentiles().get(i);
                values.getChildren().add(metricRow(names.get(i), StatisticsFormat.mean(value), value));
            }
            children.add(PercentilePlot.view(stats, summary, values));
        }
        if (result.chartTitle() != null) children.add(new Separator());
        if (result.skippedTop()) {
            var section = new VBox(9);
            children.add(section);
            offerTopValues(stats, section, "Many distinct values. Calculating frequencies may take longer.");
        } else {
            showTopValues(stats, result);
        }
    }

    private void offerTopValues(ColumnStatistics stats, VBox section, String text) {
        var heading = new Label("Top values");
        heading.getStyleClass().add("statistics-title");
        var hint = new Label(text);
        hint.setWrapText(true);
        hint.getStyleClass().add("statistics-caption");
        var calculate = new Button("Calculate top values");
        section.getChildren().setAll(heading, hint, calculate);
        calculate.setOnAction(e -> {
            var cancel = new Button("Cancel");
            section.getChildren().setAll(heading, new HBox(8, new Label("Calculating…"), cancel));
            cancel.setOnAction(event -> {
                session.cancel();
                offerTopValues(stats, section, "Calculation cancelled.");
            });
            session.topValues(source, field.getValue(), predicate, stats, result -> {
                metrics.getChildren().remove(section);
                showTopValues(stats, result);
            }, error -> {
                String message = String.valueOf(error.getMessage());
                offerTopValues(stats, section, message.toLowerCase(Locale.ROOT).contains("out of memory")
                        ? "Memory limit reached. Narrow the filter and try again."
                        : "Could not calculate top values. " + message);
            });
        });
    }

    private void showTopValues(ColumnStatistics stats, ColumnDistribution result) {
        // A complete frequency table gives the exact cardinality even for large files.
        if (result.others() == 0) {
            distinctName.setText("Distinct");
            distinctValue.setText(number(result.top().size()));
        }
        metrics.getChildren().add(StatisticsCharts.topValues(result, stats.present(), pie, selected -> pie = selected,
                index -> filterBy.accept(QuickFilter.top(field.getValue(), stats.type(), result, index))));
    }

    private static String number(long value) { return String.format(Locale.US, "%,d", value); }

    private void message(String text) {
        var label = new Label(text);
        label.setWrapText(true);
        metrics.getChildren().add(label);
    }

    private void title(String text) {
        var label = new Label(text);
        label.getStyleClass().add("statistics-title");
        metrics.getChildren().add(label);
    }

    private static VBox completeness(ColumnStatistics stats) {
        var present = new Region();
        present.getStyleClass().add("statistics-bar");
        var track = new StackPane(present);
        track.setAlignment(Pos.CENTER_LEFT);
        track.getStyleClass().add("missing-track");
        track.setPrefHeight(8);
        present.maxWidthProperty().bind(track.widthProperty().multiply((double) stats.present() / stats.rows()));
        return new VBox(9, track,
                countRow("Non-null", stats.present(), stats.rows(), "present-dot"),
                countRow("Null", stats.missing(), stats.rows(), "missing-dot"));
    }

    private static HBox countRow(String name, long count, long total, String style) {
        var caption = new Label(name);
        var dot = new Circle(4);
        dot.getStyleClass().add(style);
        caption.setGraphic(dot);
        String value = StatisticsFormat.countWithPercent(count, total);
        return metricRow(caption, value, value);
    }

    private static FlowPane pair(VBox first, VBox second) {
        var row = new FlowPane(14, 15, first, second);
        row.setMinWidth(0);
        // Use a full row for each metric when two complete numbers would not fit.
        var left = (Label) first.getChildren().get(1);
        var right = (Label) second.getChildren().get(1);
        var width = Bindings.createDoubleBinding(() -> {
            double available = row.getWidth();
            double half = Math.floor((available - row.getHgap()) / 2);
            double needed = Math.max(left.prefWidth(-1), right.prefWidth(-1));
            return half >= needed ? half : available;
        }, row.widthProperty(), left.fontProperty(), right.fontProperty(), left.skinProperty(), right.skinProperty());
        first.prefWidthProperty().bind(width);
        second.prefWidthProperty().bind(width);
        return row;
    }

    private static VBox cell(String key, String text, String raw) {
        var caption = new Label(key);
        caption.getStyleClass().add("summary-key");
        var value = new Label(text);
        value.getStyleClass().add("summary-value");
        value.setWrapText(true);
        value.setMinWidth(0);
        value.setTooltip(new Tooltip(raw));
        var cell = new VBox(5, caption, value);
        cell.setMinWidth(0);
        return cell;
    }

    private static HBox metricRow(String key, String value, String detail) {
        return metricRow(new Label(key), value, detail);
    }

    private static HBox metricRow(Label caption, String value, String detail) {
        caption.setMinWidth(USE_PREF_SIZE);
        caption.getStyleClass().add("statistics-caption");
        var label = new Label(value);
        label.setTooltip(new Tooltip(detail));
        label.setAlignment(Pos.CENTER_RIGHT);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMinWidth(0);
        label.setWrapText(true);
        HBox.setHgrow(label, Priority.ALWAYS);
        return new HBox(10, caption, label);
    }

    void close() { session.close(); }
}
