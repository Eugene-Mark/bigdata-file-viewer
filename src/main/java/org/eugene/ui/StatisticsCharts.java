package org.eugene.ui;

import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.scene.text.Text;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;
import org.eugene.core.parquet.filter.ColumnDistribution.Entry;
import org.eugene.core.parquet.filter.ColumnDistribution;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class StatisticsCharts {
    private StatisticsCharts() {}

    static void clickable(Node node, Runnable action) {
        node.setCursor(Cursor.HAND);
        node.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY
                    && event.isStillSincePress() && event.getClickCount() == 1) {
                event.consume();
                action.run();
            }
        });
    }

    private static VBox frequency(String name, long count, long total, boolean other, Color color) {
        var value = new Label(name.isEmpty() ? "(empty string)" : name.replaceAll("[\\r\\n\\t]", " "));
        value.setMinWidth(0);
        value.setMaxWidth(Double.MAX_VALUE);
        value.setTooltip(new Tooltip(name));
        HBox.setHgrow(value, Priority.ALWAYS);
        if (other) value.getStyleClass().add("statistics-caption");
        var number = new Label(StatisticsFormat.countWithPercent(count, total));
        number.setMinWidth(Region.USE_PREF_SIZE);
        number.setTooltip(new Tooltip("Share of non-null rows. Click to filter."));
        if (color != null) {
            value.setGraphic(new Circle(5, color));
            value.setGraphicTextGap(7);
            return new VBox(new HBox(8, value, number));
        }
        var fill = new Region();
        fill.getStyleClass().add("statistics-bar");
        var track = new StackPane(fill);
        track.setAlignment(Pos.CENTER_LEFT);
        track.getStyleClass().add("statistics-track");
        track.setPrefHeight(5);
        fill.maxWidthProperty().bind(track.widthProperty().multiply((double) count / total));
        return new VBox(5, new HBox(8, value, number), track);
    }

    private static final List<String> COLORS = List.of("#007e73", "#4166b2", "#b55519", "#8352a2",
            "#a7355a", "#267794", "#60762b", "#a14034", "#6353ba", "#986607", "#616a78");

    static VBox topValues(ColumnDistribution result, long total, boolean pie, Consumer<Boolean> onChange,
                          IntConsumer filter) {
        var entries = new ArrayList<>(result.top());
        if (result.others() > 0) entries.add(new Entry("Others", result.others()));
        var heading = new Label("Top values");
        heading.getStyleClass().add("statistics-title");
        heading.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(heading, Priority.ALWAYS);
        var bars = new ToggleButton("Bars");
        var slices = new ToggleButton("Pie");
        var group = new ToggleGroup();
        group.getToggles().addAll(bars, slices);
        var header = new HBox(3, heading, bars, slices);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("distribution-switch");
        var body = new VBox(11);
        Runnable render = () -> {
            boolean showPie = slices.isSelected();
            body.getChildren().clear();
            if (showPie) body.getChildren().add(pie(entries, total, result.top().size(), filter));
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i);
                boolean other = i == result.top().size();
                Color color = showPie ? color(i, other) : null;
                var row = frequency(entry.label(), entry.count(), total, other, color);
                int index = i;
                clickable(row, () -> filter.accept(index));
                body.getChildren().add(row);
            }
        };
        group.selectToggle(pie ? slices : bars);
        render.run();
        group.selectedToggleProperty().addListener((o, previous, next) -> {
            if (next == null) {
                group.selectToggle(previous);
                return;
            }
            onChange.accept(next == slices);
            render.run();
        });
        return new VBox(10, header, body);
    }

    private static Color color(int index, boolean other) {
        return Color.web(COLORS.get(other ? COLORS.size() - 1 : index));
    }

    private static StackPane pie(List<Entry> entries, long total, int topCount, IntConsumer filter) {
        var chart = new Group();
        var labels = new Group();
        labels.setMouseTransparent(true);
        double angle = 90;
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i);
            double share = (double) entry.count() / total;
            double sweep = 360 * share;
            var arc = new Arc(0, 0, 88, 88, angle, -sweep);
            arc.setType(ArcType.ROUND);
            arc.setFill(color(i, i == topCount));
            arc.getStyleClass().add("distribution-slice");
            String detail = entry.label() + "\n" + StatisticsFormat.countWithPercent(entry.count(), total);
            var tooltip = new Tooltip(detail + "\nClick to filter");
            tooltip.setShowDelay(Duration.millis(120));
            Tooltip.install(arc, tooltip);
            arc.setAccessibleText(detail);
            int index = i;
            clickable(arc, () -> filter.accept(index));
            chart.getChildren().add(arc);
            if (share >= 0.095) {
                double center = Math.toRadians(angle - sweep / 2);
                double radius = entries.size() == 1 ? 0 : 59;
                var text = new Text(String.format(Locale.US, "%.0f%%", share * 100));
                text.setFont(Font.font("System", FontWeight.BOLD, 12));
                text.getStyleClass().add("distribution-percent");
                text.setTextOrigin(javafx.geometry.VPos.CENTER);
                text.setX(radius * Math.cos(center) - text.getLayoutBounds().getWidth() / 2);
                text.setY(-radius * Math.sin(center));
                labels.getChildren().add(text);
            }
            angle -= sweep;
        }
        chart.getChildren().add(labels);
        return new StackPane(chart);
    }
}
