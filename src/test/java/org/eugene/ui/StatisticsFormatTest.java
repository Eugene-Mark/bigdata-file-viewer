package org.eugene.ui;

import org.junit.Test;

import java.math.BigDecimal;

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

    @Test public void compactAxesKeepRoomForPeakAndZero() {
        assertEquals("0", StatisticsFormat.compact(0));
        assertEquals("50.1K", StatisticsFormat.compact(50099.75));
        assertEquals("2.5M", StatisticsFormat.compact(StatisticsFormat.axisCeiling(2435000)));
        assertEquals("-1.25K", StatisticsFormat.compact(-1250));
        assertEquals(1.0, StatisticsFormat.axisCeiling(1), 0.0);
    }

    @Test public void tooltipsUseInclusiveIntegerRangesAndShowDecimalBoundaries() {
        var edge = new BigDecimal("10099.95");
        assertEquals("100 – 10,099", StatisticsFormat.interval(BigDecimal.valueOf(100), edge, true, false));
        assertEquals("10,100 – 20,099", StatisticsFormat.interval(edge, BigDecimal.valueOf(20099), true, true));
        assertEquals("0 to < 0.25", StatisticsFormat.interval(BigDecimal.ZERO, new BigDecimal("0.25"), false, false));
    }

    @Test public void percentilePositionsUseValueScaleAndHandleTies() {
        assertEquals(0.5, StatisticsFormat.position("7", "7", "7"), 0);
        assertEquals(0.95, StatisticsFormat.position("90", "-100", "100"), 0);
        assertEquals(0.99, StatisticsFormat.position("98", "-100", "100"), 0);
        assertEquals(0.25, StatisticsFormat.position("9007199254740993", "9007199254740992", "9007199254740996"), 0);
        assertEquals(1, StatisticsFormat.position("101", "0", "100"), 0);
    }
}
