package org.eugene.controller;

import org.junit.Test;

import java.util.HexFormat;

import static org.junit.Assert.assertEquals;

public class Int96TimestampTest {
    private static String decode(String hex) {
        return Int96Timestamp.format(HexFormat.of().parseHex(hex));
    }

    @Test
    public void preservesMidnightAndTheLastNanosecondBeforeTheEpoch() {
        assertEquals("1969-12-31 23:59:59.999999999", decode("ffff4e91944e00008b3d2500"));
        assertEquals("1970-01-01 00:00:00", decode("00000000000000008c3d2500"));
        assertEquals("1970-01-01 00:00:00.000000001", decode("01000000000000008c3d2500"));
        assertEquals("1970-01-01 00:00:00.001", decode("40420f00000000008c3d2500"));
    }

    @Test
    public void keepsHexForInvalidLengthTimeOrDay() {
        for (String hex : new String[]{"010203", "ffffffffffffffff8c3d2500", "00004f91944e00008c3d2500",
                "000000000000000000000000", "0000000000000000ffffffff"}) {
            assertEquals(hex, decode(hex));
        }
    }
}
