package org.eugene.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import org.eugene.core.parquet.filter.ColumnDistribution.Numeric;
import org.eugene.core.parquet.filter.ColumnStatistics;

import java.util.List;

import static org.eugene.ui.StatisticsFormat.mean;
import static org.eugene.ui.StatisticsFormat.position;

/** Fixed label targets stay selectable when several percentiles share a value. */
final class PercentilePlot extends Pane {
    private static final List<String> NAMES = List.of("P25", "P50", "P75", "P95", "P99");
    private final double[] positions = new double[5];
    private final Button[] buttons = new Button[5];
    private final Circle[] points = new Circle[5];
    private final Line[] leaders = new Line[5];
    private final Rectangle middle = new Rectangle();
    private final Line axis = new Line();
    private final Line median = new Line();
    private final Rectangle average = new Rectangle(9, 9);
    private final double meanPosition;
    private final Label detail = new Label();
    private final Label value = new Label();
    private final Numeric summary;

    static VBox view(ColumnStatistics stats, Numeric summary, VBox values) {
        var plot = new PercentilePlot(stats, summary);
        var min = new Label("Min");
        var max = new Label("Max");
        min.setTooltip(new Tooltip(StatisticsFormat.format(stats.minimum())));
        max.setTooltip(new Tooltip(StatisticsFormat.format(stats.maximum())));
        var key = new Label("Mean");
        var diamond = new Rectangle(8, 8);
        diamond.setRotate(45);
        diamond.getStyleClass().add("mean-marker");
        key.setGraphic(diamond);
        key.setGraphicTextGap(6);
        key.setAlignment(Pos.CENTER);
        key.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(key, Priority.ALWAYS);
        var legend = new HBox(min, key, max);
        legend.getStyleClass().add("percentile-legend");
        var selection = new HBox(8, plot.detail, plot.value);
        selection.setAlignment(Pos.CENTER_LEFT);
        selection.getStyleClass().add("percentile-selection");
        var note = new Label("The band spans the middle 50% of values.");
        note.setWrapText(true);
        note.getStyleClass().add("statistics-caption");
        var toggle = new Button("Show all values");
        values.setVisible(false);
        values.managedProperty().bind(values.visibleProperty());
        toggle.setOnAction(e -> {
            values.setVisible(!values.isVisible());
            toggle.setText(values.isVisible() ? "Hide values" : "Show all values");
        });
        return new VBox(7, plot, legend, selection, note, toggle, values);
    }

    private PercentilePlot(ColumnStatistics stats, Numeric summary) {
        this.summary = summary;
        setMinSize(0, 86);
        setPrefSize(260, 86);
        setMaxHeight(86);
        meanPosition = position(stats.mean(), stats.minimum(), stats.maximum());
        average.setRotate(45);
        average.getStyleClass().add("mean-marker");
        Tooltip.install(average, new Tooltip("Mean  " + mean(stats.mean())));
        axis.getStyleClass().add("percentile-axis");
        median.getStyleClass().add("percentile-median");
        middle.getStyleClass().add("percentile-band");
        getChildren().addAll(axis, middle, median);
        detail.setMinWidth(USE_PREF_SIZE);
        value.setMinWidth(0);
        value.setWrapText(true);
        value.setMaxWidth(Double.MAX_VALUE);
        value.setAlignment(Pos.CENTER_RIGHT);
        HBox.setHgrow(value, Priority.ALWAYS);
        for (int i = 0; i < positions.length; i++) {
            int index = i;
            String raw = summary.percentiles().get(i);
            positions[i] = position(raw, stats.minimum(), stats.maximum());
            var button = buttons[i] = new Button(NAMES.get(i));
            button.getStyleClass().add("percentile-key");
            button.setTooltip(new Tooltip(raw));
            button.setAccessibleText(NAMES.get(i) + " " + raw);
            button.setOnAction(e -> select(index));
            button.setOnMouseEntered(e -> select(index));
            button.focusedProperty().addListener((o, old, focused) -> {
                if (focused) select(index);
            });
            var point = points[i] = new Circle(3.5);
            point.getStyleClass().add("percentile-point");
            point.setOnMouseEntered(e -> select(index));
            var line = leaders[i] = new Line();
            line.getStyleClass().add("percentile-leader");
            getChildren().addAll(line, button);
        }
        getChildren().addAll(points);
        getChildren().add(average);
        select(1);
    }

    private void select(int index) {
        for (int i = 0; i < buttons.length; i++) {
            var active = javafx.css.PseudoClass.getPseudoClass("active");
            buttons[i].pseudoClassStateChanged(active, i == index);
            leaders[i].pseudoClassStateChanged(active, i == index);
            points[i].setRadius(i == index ? 5 : 3.5);
        }
        String raw = summary.percentiles().get(index);
        detail.setText(index == 1 ? "Median (P50)" : NAMES.get(index));
        value.setText(mean(raw));
        value.setTooltip(new Tooltip(raw));
    }

    @Override protected void layoutChildren() {
        double width = Math.max(0, getWidth() - 14);
        double step = getWidth() / positions.length;
        axis.setStartX(7);
        axis.setEndX(width + 7);
        axis.setStartY(60);
        axis.setEndY(60);
        middle.setX(7 + positions[0] * width);
        middle.setY(52);
        middle.setWidth(Math.max(0, (positions[2] - positions[0]) * width));
        middle.setHeight(16);
        median.setStartX(7 + positions[1] * width);
        median.setEndX(median.getStartX());
        median.setStartY(49);
        median.setEndY(71);
        average.setX(7 + meanPosition * width - 4.5);
        average.setY(74);
        for (int i = 0; i < buttons.length; i++) {
            double x = 7 + positions[i] * width;
            buttons[i].resizeRelocate(i * step + 1, 0, Math.max(0, step - 2), 26);
            leaders[i].setStartX((i + 0.5) * step);
            leaders[i].setStartY(28);
            leaders[i].setEndX(x);
            leaders[i].setEndY(60);
            points[i].setCenterX(x);
            points[i].setCenterY(60);
        }
    }
}
