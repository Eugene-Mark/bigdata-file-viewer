package org.eugene.ui;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.eugene.controller.ViewerRows;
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
    private final Consumer<String> highlight;
    private ViewerRows source;
    private String predicate = "";
    private long count;
    private boolean expanded;

    StatisticsPane(Consumer<String> highlight) {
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
            columnType.setText("");
            field.setTooltip(null);
            if (expanded && after != null) refresh();
        });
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
        switch (event.state()) {
            case PREVIEWING, FAILED -> {
                predicate = null;
                scope.setTooltip(null);
                session.cancel();
                metrics.getChildren().clear();
                scope.setText(event.state() == FilterSession.State.FAILED
                        ? "Fix or clear the filter to see statistics." : "Waiting for filter…");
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
        scope.setText((predicate.isEmpty() ? "All rows" : "Filtered") + "  ·  " + number(count) + " rows");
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
        metric("Non-null", StatisticsFormat.countWithPercent(stats.present(), stats.rows()));
        metric("Null", StatisticsFormat.countWithPercent(stats.missing(), stats.rows()));
        if (stats.distinct() != null) {
            metric(stats.approximate() ? "Distinct (est.)" : "Distinct", number(stats.distinct()));
        }
        if (stats.minimum() != null) {
            metrics.getChildren().add(new Separator());
            title(stats.mean() == null ? "Range" : "Numeric summary");
            metric("Minimum", format(stats.minimum()));
            metric("Maximum", format(stats.maximum()));
            if (stats.mean() != null) {
                metric("Mean", StatisticsFormat.mean(stats.mean()), stats.mean());
                metric("Sum", format(stats.sum()));
            }
        }
        if (stats.present() == 0) message("All values are null.");
        else if (stats.distinct() == null) message("Only counts are available for this type.");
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

    private void metric(String key, String value) {
        metric(key, value, value);
    }

    private void metric(String key, String value, String detail) {
        var caption = new Label(key);
        caption.setMinWidth(USE_PREF_SIZE);
        caption.getStyleClass().add("statistics-caption");
        var label = new Label(value);
        label.setTooltip(new Tooltip(detail));
        label.setAlignment(Pos.CENTER_RIGHT);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMinWidth(0);
        label.setWrapText(true);
        HBox.setHgrow(label, Priority.ALWAYS);
        metrics.getChildren().add(new HBox(10, caption, label));
    }

    void close() { session.close(); }
}
