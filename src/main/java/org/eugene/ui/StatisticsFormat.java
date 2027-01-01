package org.eugene.ui;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

final class StatisticsFormat {
    private StatisticsFormat() {}

    static String countWithPercent(long count, long total) {
        return String.format(Locale.US, "%,d (%.2f%%)", count, total == 0 ? 0 : 100.0 * count / total);
    }

    static double position(String raw, String minimum, String maximum) {
        var low = new BigDecimal(minimum);
        var span = new BigDecimal(maximum).subtract(low);
        if (span.signum() == 0) return 0.5;
        double ratio = new BigDecimal(raw).subtract(low).divide(span, java.math.MathContext.DECIMAL64).doubleValue();
        return Math.max(0, Math.min(1, ratio));
    }

    static String interval(BigDecimal start, BigDecimal end, boolean integral, boolean last) {
        if (integral) {
            start = start.setScale(0, java.math.RoundingMode.CEILING);
            if (!last) end = end.setScale(0, java.math.RoundingMode.CEILING).subtract(BigDecimal.ONE);
        }
        return format(start.stripTrailingZeros().toPlainString()) + (last || integral ? " – " : " to < ")
                + format(end.stripTrailingZeros().toPlainString());
    }

    static double axisCeiling(long peak) {
        if (peak <= 4) return Math.max(1, peak);
        if (peak < 20) return Math.ceil(peak / 4.0) * 4;
        double unit = Math.pow(10, Math.floor(Math.log10(peak)) - 1);
        return Math.ceil(peak / unit) * unit;
    }

    static String compact(double value) {
        int scale = 0;
        while (Math.abs(value) >= 1000 && scale < 4) {
            value /= 1000;
            scale++;
        }
        var rounded = BigDecimal.valueOf(value).round(new java.math.MathContext(3)).stripTrailingZeros();
        String number = rounded.scale() > 5 || Math.abs(value) >= 10000
                ? rounded.toString() : rounded.toPlainString();
        return number + new String[]{"", "K", "M", "B", "T"}[scale];
    }

    static String format(String value) {
        return format(value, false);
    }

    static String mean(String value) {
        return format(value, true);
    }

    private static String format(String value, boolean round) {
        try {
            var decimal = new BigDecimal(value);
            if (round && decimal.signum() != 0 && decimal.abs().compareTo(new BigDecimal("0.01")) < 0) {
                return decimal.round(new java.math.MathContext(3)).toString();
            }
            var formatter = NumberFormat.getNumberInstance(Locale.US);
            formatter.setMaximumFractionDigits(round ? 2 : Math.max(0, decimal.scale()));
            return formatter.format(decimal);
        } catch (NumberFormatException ignored) {
            return value;
        }
    }
}
