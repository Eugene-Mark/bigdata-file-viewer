package org.eugene.ui;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

final class StatisticsFormat {
    private StatisticsFormat() {}

    static String countWithPercent(long count, long total) {
        return String.format(Locale.US, "%,d (%.2f%%)", count, total == 0 ? 0 : 100.0 * count / total);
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
