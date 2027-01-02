package org.eugene.core.parquet.filter;

import java.util.Objects;

/** A single native column, with source row number as the stable tie breaker. */
public record ColumnSort(String column, boolean descending) {
    public ColumnSort {
        Objects.requireNonNull(column);
    }

    public static ColumnSort next(ColumnSort current, String column) {
        if (current == null || !current.column.equals(column)) return new ColumnSort(column, false);
        return current.descending ? null : new ColumnSort(column, true);
    }
}
