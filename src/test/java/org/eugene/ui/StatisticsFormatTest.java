package org.eugene.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class StatisticsFormatTest {
    @Test public void showsCountsWithParenthesizedPercentages() {
        assertEquals("48,599,071 (100.00%)", StatisticsFormat.countWithPercent(48599071, 48599071));
        assertEquals("0 (0.00%)", StatisticsFormat.countWithPercent(0, 48599071));
        assertEquals("25 (2.50%)", StatisticsFormat.countWithPercent(25, 1000));
        assertEquals("975 (97.50%)", StatisticsFormat.countWithPercent(975, 1000));
        assertEquals("0 (0.00%)", StatisticsFormat.countWithPercent(0, 0));
    }

    @Test public void formatsDecimalAndTemporalBoundsWithoutRounding() {
        assertEquals("1,234,567,890,123,456,789.00001", StatisticsFormat.format("1234567890123456789.00001"));
        assertEquals("2026-12-01", StatisticsFormat.format("2026-12-01"));
        assertEquals("NaN", StatisticsFormat.format("NaN"));
    }

    @Test public void compactsMeansWithoutTurningSmallValuesIntoZero() {
        assertEquals("100,528.25", StatisticsFormat.mean("100528.24869978763"));
        assertEquals("-0.000123", StatisticsFormat.mean("-0.00012345"));
        assertEquals("0", StatisticsFormat.mean("0.0"));
    }
}
