package org.eugene.controller;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.temporal.JulianFields;
import java.util.HexFormat;
import java.util.Locale;

final class Int96Timestamp {
    private static final long EPOCH_DAY_NUMBER = LocalDate.EPOCH.getLong(JulianFields.JULIAN_DAY);
    private static final DateTimeFormatter FORMAT = new DateTimeFormatterBuilder()
            .appendPattern("uuuu-MM-dd HH:mm:ss")
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
            .toFormatter(Locale.ROOT);

    private Int96Timestamp() {}

    // Legacy INT96 carries no time zone. Keep the encoded time of day unchanged.
    static String format(byte[] bytes) {
        if (bytes.length != 12) return HexFormat.of().formatHex(bytes);
        var input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        long nanos = input.getLong();
        var date = LocalDate.ofEpochDay(input.getInt() - EPOCH_DAY_NUMBER);
        if (!ChronoField.NANO_OF_DAY.range().isValidValue(nanos)
                || date.getYear() < 1 || date.getYear() > 9999) {
            return HexFormat.of().formatHex(bytes);
        }
        return FORMAT.format(date.atTime(LocalTime.ofNanoOfDay(nanos)));
    }
}
