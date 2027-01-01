package org.eugene.core.parquet.filter;

import java.util.List;

/** Detached aggregates. All charts use the non-null population. */
public record ColumnDistribution(List<Entry> top, long others, boolean skippedTop,
                                 List<Entry> buckets, String chartTitle, Numeric numeric) {
    public record Entry(String label, long count) {}
    public record Numeric(String deviation, List<String> percentiles, boolean approximate) {}
}
