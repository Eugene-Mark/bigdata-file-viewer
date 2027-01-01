package org.eugene.ui;

import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.text.TextAlignment;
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
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");
    private final Line left = new Line();
    private final Line right = new Line();
    private final Button min;
    private final Button max;
    private final Button key;
    private final Numeric summary;

    static VBox view(ColumnStatistics stats, Numeric summary, VBox values) {
        var plot = new PercentilePlot(stats, summary);
        var legend = new HBox(4, plot.min, plot.key, plot.max);
        legend.setAlignment(Pos.CENTER);
        legend.setFillHeight(true);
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
        min = marker("Min", stats.minimum(), left, Pos.CENTER_LEFT);
        max = marker("Max", stats.maximum(), right, Pos.CENTER_RIGHT);
        key = marker("Mean", stats.mean(), average, Pos.CENTER);
        left.getStyleClass().add("percentile-end");
        right.getStyleClass().add("percentile-end");
        axis.getStyleClass().add("percentile-axis");
        median.getStyleClass().add("percentile-median");
        middle.getStyleClass().add("percentile-band");
        getChildren().addAll(axis, middle, median, left, right);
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

    private Button marker(String name, String raw, Node mark, Pos alignment) {
        boolean endpoint = mark != average;
        String formatted = endpoint ? StatisticsFormat.format(raw) : mean(raw);
        var title = new Label(name);
        if (!endpoint) {
            var diamond = new Rectangle(8, 8);
            diamond.setRotate(45);
            diamond.getStyleClass().add("mean-marker");
            title.setGraphic(diamond);
            title.setGraphicTextGap(6);
        }
        var button = new Button(formatted, title);
        button.setContentDisplay(ContentDisplay.TOP);
        button.setGraphicTextGap(2);
        button.getStyleClass().add("percentile-key");
        button.setAlignment(alignment);
        button.setTextAlignment(mark == left ? TextAlignment.LEFT
                : mark == right ? TextAlignment.RIGHT : TextAlignment.CENTER);
        button.setTooltip(new Tooltip(raw));
        button.setAccessibleText(name + " " + raw);
        button.setMinWidth(0);
        button.setPrefWidth(88);
        button.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        button.setWrapText(true);
        HBox.setHgrow(button, Priority.ALWAYS);
        Runnable choose = () -> highlight(button, name, formatted, raw);
        button.setOnAction(e -> choose.run());
        button.setOnMouseEntered(e -> choose.run());
        button.focusedProperty().addListener((o, old, focused) -> {
            if (focused) choose.run();
        });
        mark.setCursor(javafx.scene.Cursor.HAND);
        mark.setOnMouseEntered(e -> choose.run());
        mark.setOnMouseClicked(e -> choose.run());
        Tooltip.install(mark, new Tooltip(name + "  " + formatted));
        return button;
    }

    private void select(int index) {
        String raw = summary.percentiles().get(index);
        highlight(buttons[index], index == 1 ? "Median (P50)" : NAMES.get(index), mean(raw), raw);
    }

    private void highlight(Button selected, String name, String formatted, String raw) {
        for (int i = 0; i < buttons.length; i++) {
            boolean chosen = buttons[i] == selected;
            buttons[i].pseudoClassStateChanged(ACTIVE, chosen);
            leaders[i].pseudoClassStateChanged(ACTIVE, chosen);
            points[i].setRadius(chosen ? 5 : 3.5);
        }
        for (var button : List.of(min, key, max)) button.pseudoClassStateChanged(ACTIVE, button == selected);
        left.pseudoClassStateChanged(ACTIVE, selected == min);
        right.pseudoClassStateChanged(ACTIVE, selected == max);
        detail.setText(name);
        value.setText(formatted);
        value.setTooltip(new Tooltip(raw));
    }

    @Override protected void layoutChildren() {
        double width = Math.max(0, getWidth() - 14);
        double step = getWidth() / positions.length;
        axis.setStartX(7);
        axis.setEndX(width + 7);
        for (var end : List.of(left, right)) {
            end.setStartX(end == left ? axis.getStartX() : axis.getEndX());
            end.setEndX(end.getStartX());
            end.setStartY(52);
            end.setEndY(83);
        }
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
