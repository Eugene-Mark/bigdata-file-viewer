package org.eugene.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.eugene.core.parquet.filter.ColumnDistribution.Entry;

import java.util.List;

final class StatisticsCharts {
    private StatisticsCharts() {}

    static VBox frequency(String name, long count, long total, boolean other) {
        var value = new Label(name.isEmpty() ? "(empty string)" : name.replaceAll("[\\r\\n\\t]", " "));
        value.setMinWidth(0);
        value.setMaxWidth(Double.MAX_VALUE);
        value.setTooltip(new Tooltip(name));
        HBox.setHgrow(value, Priority.ALWAYS);
        if (other) value.getStyleClass().add("statistics-caption");
        var number = new Label(StatisticsFormat.countWithPercent(count, total));
        number.setMinWidth(Region.USE_PREF_SIZE);
        number.setTooltip(new Tooltip("Share of non-null rows"));
        var fill = new Region();
        fill.getStyleClass().add("statistics-bar");
        var track = new StackPane(fill);
        track.setAlignment(Pos.CENTER_LEFT);
        track.getStyleClass().add("statistics-track");
        track.setPrefHeight(5);
        fill.maxWidthProperty().bind(track.widthProperty().multiply((double) count / total));
        return new VBox(5, new HBox(8, value, number), track);
    }

    static VBox histogram(List<Entry> buckets, long total, String low, String high) {
        long peak = buckets.stream().mapToLong(Entry::count).max().orElseThrow();
        var plot = new HBox(2);
        plot.setPrefHeight(90);
        for (var entry : buckets) {
            var bar = new Region();
            bar.getStyleClass().add("statistics-bar");
            bar.setMaxHeight(entry.count() == 0 ? 0 : Math.max(1, 90.0 * entry.count() / peak));
            var slot = new StackPane(bar);
            slot.setAlignment(Pos.BOTTOM_CENTER);
            slot.setMinWidth(0);
            slot.setPrefWidth(0);
            HBox.setHgrow(slot, Priority.ALWAYS);
            String detail = entry.label() + "\n" + StatisticsFormat.countWithPercent(entry.count(), total);
            slot.setAccessibleText(detail);
            Tooltip.install(slot, new Tooltip(detail));
            plot.getChildren().add(slot);
        }
        var left = new Label(low);
        left.setMinWidth(0);
        left.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(left, Priority.ALWAYS);
        var right = new Label(buckets.size() == 1 ? "" : high);
        right.setMinWidth(0);
        left.getStyleClass().add("statistics-caption");
        right.getStyleClass().add("statistics-caption");
        return new VBox(5, plot, new HBox(6, left, right));
    }
}
