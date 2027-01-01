package org.eugene.ui;

import org.apache.parquet.schema.MessageTypeParser;
import org.junit.Test;
import java.time.ZoneId;
import static org.eugene.ui.ColumnFormat.*;
import static org.junit.Assert.*;

public class ColumnFormatTest {
    private final ColumnFormat value = new ColumnFormat("LONG", null);

    @Test public void integerEpochUsesExplicitUnitsIncludingBefore1970() {
        value.mode = Mode.MILLIS;
        assertEquals("2024-05-08 19:58:07.553Z", value.display("1715198287553"));
        value.zone = ZoneId.of("Asia/Shanghai");
        assertEquals("2024-05-09 03:58:07.553+08:00", value.display("1715198287553"));
        value.reset();
        value.mode = Mode.NANOS;
        assertEquals("1969-12-31 23:59:59.999999999Z", value.display("-1"));
        value.mode = Mode.MICROS;
        assertEquals("1970-01-01 00:00:00.000001Z", value.display("1"));
        value.mode = Mode.SECONDS;
        assertEquals("1970-01-01 00:00:01Z", value.display("1"));
        assertEquals("bad", value.display("bad"));
        assertEquals(Long.toString(Long.MAX_VALUE), value.display(Long.toString(Long.MAX_VALUE)));
    }

    @Test public void nativeAndDuckDbTimestampsAgreeWithoutShiftingWallTime() {
        var schema = MessageTypeParser.parseMessageType("""
            message t {
              optional int64 ts (TIMESTAMP(MICROS,true));
              optional int64 wall (TIMESTAMP(MILLIS,false));
              optional int32 day (DATE);
              optional int64 clock (TIME(MICROS,false));
            }""");
        var ts = new ColumnFormat("LONG", schema.getType("ts"));
        ts.style = Style.ISO;
        ts.zone = ZoneId.of("America/New_York");
        assertEquals("1969-12-31T19:00:00.123456-05:00", ts.display("123456"));
        assertEquals(ts.display("123456"), ts.display("1970-01-01 00:00:00.123456+00"));
        var wall = new ColumnFormat("LONG", schema.getType("wall"));
        wall.style = Style.STANDARD;
        wall.zone = ts.zone;
        assertEquals("1970-01-01 00:00:00.001", wall.display("1"));
        assertEquals(wall.display("1"), wall.display("1970-01-01 00:00:00.001"));
        var date = new ColumnFormat("INT", schema.getType("day"));
        date.style = Style.EUROPEAN;
        assertEquals("02/01/1970", date.display("1"));
        assertEquals(date.display("1"), date.display("1970-01-02"));
        var time = new ColumnFormat("LONG", schema.getType("clock"));
        time.style = Style.STANDARD;
        assertEquals("00:00:00.000001", time.display("1"));
        assertEquals(time.display("1"), time.display("00:00:00.000001"));
    }

    @Test public void groupingAndScientificPreservePrecision() {
        value.grouping = true;
        assertEquals("9,007,199,254,740,993", value.display("9007199254740993"));
        assertEquals("0.000000000123", value.display("1.23E-10"));
        assertEquals("999.995", value.display("999.995"));
        assertEquals(Mode.ORIGINAL, value.mode);
        value.grouping = false;
        assertEquals("1.23E-10", value.display("1.23E-10"));
        value.mode = Mode.SCIENTIFIC;
        assertEquals("1.23E-7", value.display("0.000000123"));
        assertEquals("NaN", value.display("NaN"));
        value.reset();
        assertEquals("000001", value.display("000001"));
        assertFalse(value.grouping);
    }

    @Test public void durationUsesMillisecondsAndKeepsFractionalSeconds() {
        value.mode = Mode.DURATION;
        assertEquals("0 ms", value.display("0"));
        assertEquals("999 ms", value.display("999"));
        assertEquals("1s", value.display("1000"));
        assertEquals("-3.5s", value.display("-3500"));
        assertEquals("2m 5s", value.display("125000"));
        assertEquals("1h 0s", value.display("3600000"));
        assertEquals("1h 1m 1.001s", value.display("3661001"));
        value.reset();
        assertEquals("125000", value.display("125000"));
    }

    @Test public void percentageAndFileSizeUseTheirOwnUnits() {
        value.mode = Mode.PERCENT;
        assertEquals("98.25%", value.display("0.9825"));
        value.mode = Mode.BYTES;
        assertEquals("1 GiB", value.display("1073741824"));
        assertEquals("1.46 KiB", value.display("1500"));
        value.reset();
        assertEquals("1500", value.display("1500"));
    }

    @Test public void blankAndInvisibleValuesRemainDistinct() {
        assertEquals("NULL", value.display(null));
        assertEquals("", value.display(""));
        assertEquals("EMPTY", value.display("EMPTY"));
        assertEquals("NULL", value.display("NULL"));
        assertEquals("  ", value.display("  "));
        value.whitespace = true;
        assertEquals("", value.display(""));
        assertEquals("·a→b␍↵", value.display(" a\tb\r\n"));
        assertEquals("3 characters  ·  8 UTF-8 bytes", CellValue.size("A€😀"));
    }
}
