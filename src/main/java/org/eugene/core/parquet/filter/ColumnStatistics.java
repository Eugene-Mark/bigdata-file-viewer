package org.eugene.core.parquet.filter;

/** Detached scalar results. A null metric is unavailable or has no non-null input. */
public record ColumnStatistics(String type, long rows, long present, Long distinct, boolean approximate,
                               String minimum, String maximum, String mean, String sum) {
    public long missing() { return rows - present; }

    static boolean numeric(String type) {
        if (type.startsWith("DECIMAL(") && type.endsWith(")")) return true;
        return switch (type) {
            case "TINYINT", "SMALLINT", "INTEGER", "BIGINT", "HUGEINT", "UTINYINT",
                    "USMALLINT", "UINTEGER", "UBIGINT", "UHUGEINT", "FLOAT", "DOUBLE" -> true;
            default -> false;
        };
    }
}
