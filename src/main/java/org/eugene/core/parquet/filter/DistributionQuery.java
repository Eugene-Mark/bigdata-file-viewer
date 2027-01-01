package org.eugene.core.parquet.filter;

import org.eugene.core.parquet.filter.ColumnDistribution.Entry;
import org.eugene.core.parquet.filter.ColumnDistribution.Numeric;
import org.eugene.core.parquet.filter.ColumnDistribution.Range;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class DistributionQuery {
    enum Mode { DEFAULT, UNIX_MILLIS, TOP_ONLY }

    private static final int MAX_GROUPS = 100_000;
    private static final int BINS = 20;
    private final Statement statement;
    private final String from;
    private final FilterTask task;

    DistributionQuery(Statement statement, String from, FilterTask task) {
        this.statement = statement;
        this.from = from;
        this.task = task;
    }

    ColumnDistribution read(ColumnStatistics stats, Mode mode) throws SQLException {
        if (stats.distinct() == null || stats.present() == 0) {
            return new ColumnDistribution(List.of(), 0, false, List.of(), null, null);
        }
        boolean skip = mode != Mode.TOP_ONLY && stats.distinct() > MAX_GROUPS;
        List<Entry> top = skip ? List.of() : topValues();
        long others = skip ? 0 : stats.present() - top.stream().mapToLong(Entry::count).sum();
        if (mode == Mode.TOP_ONLY) {
            return new ColumnDistribution(top, others, false, List.of(), null, null);
        }
        boolean unixMillis = mode == Mode.UNIX_MILLIS;
        List<Entry> buckets = List.of();
        String title = null;
        Numeric numeric = null;
        String type = stats.type();
        if (unixMillis || type.equals("DATE") || type.startsWith("TIMESTAMP")) {
            try {
                var start = date(stats.minimum(), unixMillis);
                var end = date(stats.maximum(), unixMillis);
                var unit = ChronoUnit.DAYS.between(start, end) < 31 ? ChronoUnit.DAYS
                        : ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)) < 36
                        ? ChronoUnit.MONTHS : ChronoUnit.YEARS;
                buckets = calendar(start, end, unit, unixMillis);
                title = switch (unit) {
                    case DAYS -> "Daily";
                    case MONTHS -> "Monthly";
                    default -> end.getYear() - start.getYear() >= 36 ? "Multi-year" : "Yearly";
                };
                title += " distribution" + (unixMillis || type.contains("TIME ZONE") ? " (UTC)" : "");
            } catch (java.time.DateTimeException | NumberFormatException invalid) {
                title = "Date range unavailable";
            }
        } else if (type.startsWith("TIME")) {
            var hours = new ArrayList<String>();
            for (int i = 0; i < 24; i++) hours.add(String.format(Locale.ROOT, "%02d:00", i));
            var edges = new ArrayList<>(hours);
            edges.add(null);
            buckets = group("hour(v)", hours, edges);
            title = "Hourly distribution";
        } else if (ColumnStatistics.numeric(type)) {
            try {
                buckets = histogram(new BigDecimal(stats.minimum()), new BigDecimal(stats.maximum()), type);
                title = "Histogram";
                numeric = numeric(stats.present() > 100_000);
            } catch (NumberFormatException invalid) {
                title = "Range contains non-finite values";
            }
        }
        return new ColumnDistribution(top, others, skip, buckets, title, numeric);
    }

    private List<Entry> topValues() throws SQLException {
        task.check();
        var values = new ArrayList<Entry>();
        try (var rows = statement.executeQuery("SELECT v::VARCHAR, count(*)" + from
                + " GROUP BY v ORDER BY count(*) DESC, v ASC LIMIT 10")) {
            while (rows.next()) values.add(new Entry(rows.getString(1), rows.getLong(2)));
        }
        return List.copyOf(values);
    }

    private Numeric numeric(boolean approximate) throws SQLException {
        task.check();
        String function = approximate ? "approx_quantile(v::DOUBLE" : "quantile_cont(v";
        String sql = "SELECT sd, q[1], q[2], q[3], q[4], q[5] FROM (SELECT stddev_pop(v) AS sd, "
                + function + ", [0.25, 0.50, 0.75, 0.95, 0.99]) AS q" + from + ") qstats";
        try (var rows = statement.executeQuery(sql)) {
            if (!rows.next()) throw new SQLException("Missing percentiles");
            var values = new ArrayList<String>();
            for (int i = 2; i <= 6; i++) values.add(rows.getString(i));
            return new Numeric(rows.getString(1), List.copyOf(values), approximate);
        }
    }

    private List<Entry> histogram(BigDecimal low, BigDecimal high, String type) throws SQLException {
        var span = high.subtract(low);
        boolean integral = type.endsWith("INT") || type.equals("INTEGER") || type.equals("UINTEGER");
        boolean discrete = integral && span.compareTo(BigDecimal.valueOf(BINS)) < 0;
        int size = span.signum() == 0 ? 1 : discrete ? span.intValueExact() + 1 : BINS;
        var width = discrete ? BigDecimal.ONE : span.divide(BigDecimal.valueOf(size));
        var labels = new ArrayList<String>();
        var edges = new ArrayList<String>();
        edges.add(null);
        var expression = new StringBuilder("CASE");
        for (int i = 0; i < size; i++) {
            var left = low.add(width.multiply(BigDecimal.valueOf(i)));
            var right = left.add(width);
            boolean last = i == size - 1;
            labels.add(size == 1 || discrete ? left.toString()
                    : "[" + left.stripTrailingZeros().toPlainString() + ", " + right.stripTrailingZeros().toPlainString() + (last ? "]" : ")"));
            if (!last) {
                // Round only integer cut points, keeping comparisons exact above 2^53.
                var edge = integral ? right.setScale(0, RoundingMode.CEILING) : right;
                edges.add(edge.toString());
                expression.append(" WHEN v < ").append(edge).append(" THEN ").append(i);
            }
        }
        edges.add(null);
        return group(size == 1 ? "0" : expression + " ELSE " + (size - 1) + " END", labels,
                discrete || size == 1 ? null : edges);
    }

    private static LocalDate date(String value, boolean millis) {
        return millis ? Instant.ofEpochMilli(Long.parseLong(value)).atZone(ZoneOffset.UTC).toLocalDate()
                : LocalDate.parse(value.split(" ", 2)[0]);
    }

    private List<Entry> calendar(LocalDate start, LocalDate end, ChronoUnit unit, boolean millis) throws SQLException {
        if (unit != ChronoUnit.DAYS) start = start.withDayOfMonth(1);
        if (unit == ChronoUnit.YEARS) start = start.withDayOfYear(1);
        long periods = unit.between(start, end) + 1;
        long step = (periods + 35) / 36;
        var labels = new ArrayList<String>();
        var edges = new ArrayList<String>();
        for (long i = 0; i < periods; i += step) {
            var date = start.plus(i, unit);
            edges.add(boundary(date, millis));
            labels.add(switch (unit) {
                case DAYS -> date.toString();
                case MONTHS -> java.time.YearMonth.from(date).toString();
                default -> step == 1 ? String.valueOf(date.getYear())
                        : date.getYear() + "–" + Math.min(end.getYear(), date.getYear() + step - 1);
            });
        }
        edges.add(boundary(start.plus(step * labels.size(), unit), millis));
        String part = unit == ChronoUnit.DAYS ? "day" : unit == ChronoUnit.MONTHS ? "month" : "year";
        String value = millis ? "epoch_ms(v::BIGINT)" : "v";
        return group("date_diff('" + part + "', DATE '" + start + "', " + value + ") // " + step, labels, edges);
    }

    private static String boundary(LocalDate date, boolean millis) {
        return millis ? Long.toString(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()) : date.toString();
    }

    private List<Entry> group(String expression, List<String> labels, List<String> edges) throws SQLException {
        task.check();
        long[] counts = new long[labels.size()];
        try (var rows = statement.executeQuery("SELECT " + expression + ", count(*)" + from + " GROUP BY 1")) {
            while (rows.next()) {
                int index = rows.getInt(1);
                if (index < 0 || index >= counts.length) throw new SQLException("Value outside chart range");
                counts[index] = rows.getLong(2);
            }
        }
        var result = new ArrayList<Entry>();
        for (int i = 0; i < counts.length; i++) {
            Range range = edges == null ? null : new Range(edges.get(i), edges.get(i + 1));
            result.add(new Entry(labels.get(i), counts[i], range));
        }
        return List.copyOf(result);
    }
}
