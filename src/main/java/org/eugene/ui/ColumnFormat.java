package org.eugene.ui;

import org.apache.parquet.schema.LogicalTypeAnnotation.*;
import org.apache.parquet.schema.Type;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.Locale;

/** Per-file, per-source-column presentation state. Never used by queries or exports. */
final class ColumnFormat {
    enum Kind { NUMBER, INTEGER, DATE, TIME, TIMESTAMP, INSTANT, TEXT, OTHER }
    enum Mode {
        ORIGINAL("Original"), DECIMAL("Decimal"), SCIENTIFIC("Scientific"),
        PERCENT("Percentage"), BYTES("Bytes (IEC)"), DURATION("Duration (ms)"),
        COMPACT("Compact number"), SCALE("Custom scale"),
        SECONDS("Seconds", 0), MILLIS("Milliseconds", 3), MICROS("Microseconds", 6), NANOS("Nanoseconds", 9);
        final String label;
        final int precision;
        Mode(String label) { this(label, -1); }
        Mode(String label, int precision) { this.label = label; this.precision = precision; }
    }
    enum Style { ORIGINAL, STANDARD, ISO, US, EUROPEAN }

    private static final DateTimeFormatter CLOCK = new DateTimeFormatterBuilder()
            .appendPattern("HH:mm:ss").appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
            .toFormatter(Locale.ROOT);
    private static final DateTimeFormatter US = DateTimeFormatter.ofPattern("MM/dd/uuuu", Locale.ROOT);
    private static final DateTimeFormatter EU = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final String[] IEC = {" B", " KiB", " MiB", " GiB", " TiB", " PiB", " EiB"};
    private static final String[] SHORT = {"", "K", "M", "B", "T", "Q"};

    final Kind kind;
    final int precision;
    Mode mode = Mode.ORIGINAL;
    Style style = Style.ORIGINAL;
    ZoneId zone = ZoneOffset.UTC;
    boolean grouping, wrap, whitespace, bars;
    int digits = -1;
    BigDecimal scale = BigDecimal.ONE;
    Range range;

    ColumnFormat(String type, Type field) {
        var logical = field == null || field.isRepetition(Type.Repetition.REPEATED)
                ? null : field.getLogicalTypeAnnotation();
        if (logical instanceof TimestampLogicalTypeAnnotation ts) {
            kind = ts.isAdjustedToUTC() ? Kind.INSTANT : Kind.TIMESTAMP;
            precision = precision(ts.getUnit());
        } else if (logical instanceof TimeLogicalTypeAnnotation t) {
            kind = Kind.TIME;
            precision = precision(t.getUnit());
        } else {
            precision = -1;
            kind = logical instanceof DateLogicalTypeAnnotation ? Kind.DATE : switch (type) {
                case "INT", "INTEGER", "LONG", "BIGINT", "SMALLINT", "TINYINT" -> Kind.INTEGER;
                case "DOUBLE", "FLOAT", "DECIMAL" -> Kind.NUMBER;
                case "TIMESTAMP" -> Kind.TIMESTAMP;
                case "DATE" -> Kind.DATE;
                case "TIME" -> Kind.TIME;
                case "STRING", "VARCHAR", "CHAR", "UNION", "PRIMITIVE" -> Kind.TEXT;
                default -> Kind.OTHER;
            };
        }
    }

    private static int precision(TimeUnit unit) {
        return switch (unit) { case MILLIS -> 3; case MICROS -> 6; case NANOS -> 9; };
    }

    boolean numeric() { return kind == Kind.INTEGER || kind == Kind.NUMBER; }
    boolean epoch() { return mode.precision >= 0; }

    void reset() {
        mode = Mode.ORIGINAL;
        style = Style.ORIGINAL;
        grouping = wrap = whitespace = bars = false;
        digits = -1;
        scale = BigDecimal.ONE;
        zone = ZoneOffset.UTC;
    }

    String display(String raw) {
        if (raw == null) return "NULL";
        if (raw.isEmpty()) return "EMPTY";
        if (whitespace) return visible(raw);
        try {
            if (epoch() || style != Style.ORIGINAL) return temporal(raw);
            if (mode != Mode.ORIGINAL) return number(new BigDecimal(raw));
        } catch (IllegalArgumentException | ArithmeticException | DateTimeException invalid) {
            // Preserve non-finite numbers, malformed timestamps and unsupported ranges.
        }
        return raw;
    }

    static String visible(String text) {
        return text.replace(" ", "·").replace("\t", "→").replace("\r", "␍")
                .replace("\n", "↵").replace("\u00a0", "⍽").replace("\u200b", "⟨ZWSP⟩");
    }

    private static Instant instant(String raw, int precision) {
        var value = BigDecimal.valueOf(Long.parseLong(raw), precision);
        long seconds = value.longValue();
        return Instant.ofEpochSecond(seconds, value.subtract(BigDecimal.valueOf(seconds)).movePointRight(9).longValueExact());
    }

    private String temporal(String raw) {
        boolean ticks = raw.matches("-?[0-9]+");
        if (kind == Kind.DATE) return date(ticks ? LocalDate.ofEpochDay(Long.parseLong(raw)) : LocalDate.parse(raw));
        if (kind == Kind.TIME) {
            var time = ticks ? LocalTime.ofNanoOfDay(BigDecimal.valueOf(Long.parseLong(raw), precision)
                    .movePointRight(9).longValueExact()) : LocalTime.parse(raw);
            return CLOCK.format(time);
        }
        LocalDateTime value;
        String suffix = "";
        if (epoch() || kind == Kind.INSTANT) {
            var point = ticks ? instant(raw, epoch() ? mode.precision : precision)
                    : OffsetDateTime.parse(raw.replace(' ', 'T').replaceFirst("\\+00$", "Z")).toInstant();
            var local = point.atZone(zone);
            value = local.toLocalDateTime();
            suffix = local.getOffset().getId();
        } else {
            value = ticks ? instant(raw, precision).atOffset(ZoneOffset.UTC).toLocalDateTime()
                    : LocalDateTime.parse(raw.replace(' ', 'T'));
        }
        return date(value.toLocalDate()) + (style == Style.ISO ? "T" : " ") + CLOCK.format(value) + suffix;
    }

    private String date(LocalDate date) {
        return switch (style) {
            case US -> US.format(date);
            case EUROPEAN -> EU.format(date);
            default -> date.toString();
        };
    }

    private String number(BigDecimal value) {
        return switch (mode) {
            case PERCENT -> decimal(value.movePointRight(2), -1) + "%";
            case SCALE -> decimal(value.multiply(scale), -1);
            case BYTES -> units(value, 1024, IEC);
            case COMPACT -> units(value, 1000, SHORT);
            case DURATION -> duration(value);
            default -> decimal(value, -1);
        };
    }

    private String units(BigDecimal value, int radix, String[] units) {
        int index = 0;
        var base = BigDecimal.valueOf(radix);
        while (value.abs().compareTo(base) >= 0 && index < units.length - 1) {
            value = value.divide(base);
            index++;
        }
        return decimal(value, 2) + units[index];
    }

    private String duration(BigDecimal millis) {
        if (millis.abs().compareTo(BigDecimal.valueOf(1000)) < 0) return decimal(millis, -1) + " ms";
        var seconds = millis.abs().movePointLeft(3);
        if (digits >= 0) seconds = seconds.setScale(digits, RoundingMode.HALF_UP);
        var parts = seconds.divideAndRemainder(BigDecimal.valueOf(60));
        var hours = parts[0].divideAndRemainder(BigDecimal.valueOf(60));
        return (millis.signum() < 0 ? "-" : "")
                + (hours[0].signum() == 0 ? "" : hours[0].toBigIntegerExact() + "h ")
                + (hours[1].signum() == 0 ? "" : hours[1].toBigIntegerExact() + "m ")
                + decimal(parts[1], -1) + "s";
    }

    private String decimal(BigDecimal value, int defaultDigits) {
        if (Math.abs((long) value.scale()) > 1024) throw new ArithmeticException();
        var fmt = new DecimalFormat(mode == Mode.SCIENTIFIC ? "0.###E0" : "#,##0.###",
                DecimalFormatSymbols.getInstance(Locale.US));
        fmt.setGroupingUsed(grouping && mode != Mode.SCIENTIFIC);
        fmt.setRoundingMode(RoundingMode.HALF_UP);
        fmt.setMinimumFractionDigits(Math.max(0, digits));
        fmt.setMaximumFractionDigits(digits >= 0 ? digits : defaultDigits >= 0 ? defaultDigits : 1024);
        return fmt.format(value);
    }

    record Range(BigDecimal min, BigDecimal max) {
        static Range of(String low, String high) {
            try {
                return low == null || high == null ? null : new Range(new BigDecimal(low).min(BigDecimal.ZERO),
                        new BigDecimal(high).max(BigDecimal.ZERO));
            } catch (NumberFormatException nonFinite) { return null; }
        }

        double position(BigDecimal value) {
            if (max.compareTo(min) == 0) return 0;
            return value.max(min).min(max).subtract(min).divide(max.subtract(min), MathContext.DECIMAL64).doubleValue();
        }
    }
}
