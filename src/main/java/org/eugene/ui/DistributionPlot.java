package org.eugene.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Line;
import javafx.util.Duration;
import org.eugene.core.parquet.filter.ColumnDistribution.Entry;
import org.eugene.core.parquet.filter.ColumnStatistics;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Keep tick marks aligned with the actual bucket edges as the dock resizes. */
final class DistributionPlot extends Pane {
    private final List<StackPane> slots = new ArrayList<>();
    private final List<Label> ticks = new ArrayList<>();
    private final List<Label> counts = new ArrayList<>();
    private final List<Line> grid = new ArrayList<>();
    private final boolean continuous;

    DistributionPlot(List<Entry> buckets, ColumnStatistics stats, boolean numeric) {
        setMinSize(0, 162);
        setPrefSize(260, 162);
        setMaxHeight(162);
        long peak = buckets.stream().mapToLong(Entry::count).max().orElseThrow();
        double ceiling = StatisticsFormat.axisCeiling(peak);
        int steps = ceiling <= 4 ? (int) ceiling : ceiling % 4 == 0 ? 4 : ceiling % 2 == 0 ? 2 : 1;
        for (int i = 0; i <= steps; i++) {
            var line = new Line();
            line.getStyleClass().add("distribution-grid");
            grid.add(line);
            getChildren().add(line);
            counts.add(tick(StatisticsFormat.compact(ceiling * i / steps)));
        }
        continuous = numeric && buckets.get(0).label().startsWith("[");
        var low = numeric ? new BigDecimal(stats.minimum()) : BigDecimal.ZERO;
        var high = numeric ? new BigDecimal(stats.maximum()) : BigDecimal.ZERO;
        var increment = continuous ? high.subtract(low).divide(BigDecimal.valueOf(buckets.size())) : BigDecimal.ONE;
        boolean integral = stats.type().endsWith("INT") || stats.type().endsWith("INTEGER");
        for (var entry : buckets) {
            var bar = new Region();
            bar.getStyleClass().add("statistics-bar");
            bar.setMaxHeight(entry.count() == 0 ? 0 : Math.max(1, 120.0 * entry.count() / ceiling));
            var slot = new StackPane(bar);
            slot.setAlignment(Pos.BOTTOM_CENTER);
            BigDecimal start = low.add(increment.multiply(BigDecimal.valueOf(slots.size())));
            String range = entry.label();
            if (numeric) {
                range = continuous ? StatisticsFormat.interval(start, start.add(increment), integral,
                        slots.size() == buckets.size() - 1) : StatisticsFormat.format(entry.label());
            }
            String detail = range + "\n" + StatisticsFormat.countWithPercent(entry.count(), stats.present());
            slot.setAccessibleText(detail);
            var tooltip = new Tooltip(detail);
            tooltip.setShowDelay(Duration.millis(120));
            Tooltip.install(slot, tooltip);
            slots.add(slot);
            getChildren().add(slot);
            ticks.add(tick(numeric ? StatisticsFormat.compact(start.doubleValue()) : entry.label()));
        }
        if (continuous) ticks.add(tick(StatisticsFormat.compact(high.doubleValue())));
    }

    private Label tick(String text) {
        var label = new Label(text);
        label.getStyleClass().add("distribution-tick");
        getChildren().add(label);
        return label;
    }

    @Override protected void layoutChildren() {
        double left = counts.stream().mapToDouble(l -> l.prefWidth(-1)).max().orElse(0) + 9;
        double width = Math.max(0, getWidth() - left);
        for (int i = 0; i < counts.size(); i++) {
            double y = 130 - 120.0 * i / (counts.size() - 1);
            var line = grid.get(i);
            line.setStartX(left);
            line.setEndX(getWidth());
            line.setStartY(y);
            line.setEndY(y);
            var label = counts.get(i);
            label.autosize();
            label.relocate(left - 7 - label.getWidth(), y - label.getHeight() / 2);
        }
        double step = width / slots.size();
        for (int i = 0; i < slots.size(); i++) {
            slots.get(i).resizeRelocate(left + step * i, 10, Math.max(0, step - 2), 120);
        }
        double longest = ticks.stream().mapToDouble(l -> l.prefWidth(-1)).max().orElse(0);
        int n = Math.min(ticks.size(), width >= 5 * (longest + 6) ? 5 : width >= 3 * (longest + 6) ? 3 : 2);
        ticks.forEach(t -> t.setVisible(false));
        for (int i = 0; i < n; i++) {
            int index = n == 1 ? 0 : (int) Math.round((double) i * (ticks.size() - 1) / (n - 1));
            var label = ticks.get(index);
            label.setVisible(true);
            double w = Math.min(label.prefWidth(-1), width / n);
            double x = left + step * (index + (continuous ? 0 : 0.5));
            label.resizeRelocate(Math.max(left, Math.min(getWidth() - w, x - w / 2)), 137, w, 20);
        }
    }

    static String describe(List<Entry> buckets, long total) {
        var counts = buckets.stream().mapToLong(Entry::count).summaryStatistics();
        if (buckets.size() == 1) return "All non-null rows fall in one bucket.";
        if (counts.getMin() >= 0.98 * counts.getMax()) {
            return String.format(Locale.US, "Each of the %d bars represents about %.1f%% of non-null rows.",
                    buckets.size(), 100.0 / buckets.size());
        }
        return String.format(Locale.US, "The tallest bar accounts for %.2f%% of non-null rows.",
                100.0 * counts.getMax() / total);
    }
}
