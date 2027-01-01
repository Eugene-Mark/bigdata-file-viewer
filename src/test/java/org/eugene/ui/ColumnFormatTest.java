package org.eugene.ui;

import org.apache.parquet.schema.MessageTypeParser;
import org.junit.Test;
import java.math.BigDecimal;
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

    @Test public void decimalAndScientificPreservePrecisionUntilRounded() {
        value.mode = Mode.DECIMAL;
        value.grouping = true;
        assertEquals("9,007,199,254,740,993", value.display("9007199254740993"));
        assertEquals("0.000000000123", value.display("1.23E-10"));
        value.digits = 2;
        assertEquals("1,000.00", value.display("999.995"));
        value.mode = Mode.SCIENTIFIC;
        assertEquals("1.23E-7", value.display("0.000000123"));
        assertEquals("NaN", value.display("NaN"));
        value.reset();
        assertEquals("000001", value.display("000001"));
        assertFalse(value.grouping);
    }

    @Test public void unitsAndCustomScale() {
        value.mode = Mode.SCALE;
        value.scale = new BigDecimal("0.01");
        value.grouping = true;
        assertEquals("1,489.84", value.display("148984"));
        value.mode = Mode.PERCENT;
        assertEquals("98.25%", value.display("0.9825"));
        value.mode = Mode.COMPACT;
        assertEquals("48.6M", value.display("48599071"));
        value.mode = Mode.BYTES;
        assertEquals("1 GiB", value.display("1073741824"));
        value.mode = Mode.DURATION;
        assertEquals("2m 5s", value.display("125000"));
        assertEquals("-3.5s", value.display("-3500"));
        assertEquals("1h 0s", value.display("3600000"));
    }

    @Test public void barsUseAStableZeroBaseline() {
        var r = Range.of("-50", "150");
        assertEquals(.25, r.position(BigDecimal.ZERO), .00001);
        assertEquals(1, r.position(new BigDecimal("150")), 0);
        assertEquals(.5, Range.of("1", "10").position(new BigDecimal("5")), 0);
        assertEquals(0, Range.of("0", "0").position(BigDecimal.ZERO), 0);
        assertNull(Range.of(null, null));
        assertNull(Range.of("0", "NaN"));
    }

    @Test public void blankAndInvisibleValuesRemainDistinct() {
        assertEquals("NULL", value.display(null));
        assertEquals("EMPTY", value.display(""));
        assertEquals("  ", value.display("  "));
        value.whitespace = true;
        assertEquals("·a→b␍↵", value.display(" a\tb\r\n"));
        assertEquals("3 characters  ·  8 UTF-8 bytes", CellValue.size("A€😀"));
    }
}
