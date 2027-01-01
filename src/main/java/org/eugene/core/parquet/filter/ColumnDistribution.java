package org.eugene.core.parquet.filter;

import java.util.List;

/** Detached aggregates. All charts use the non-null population. */
public record ColumnDistribution(List<Entry> top, long others, boolean skippedTop,
                                 List<Entry> buckets, String chartTitle, Numeric numeric) {
    public record Entry(String label, long count, Range range) {
        public Entry(String label, long count) { this(label, count, null); }
    }

    /** Inclusive start, exclusive end. A missing bound extends to the edge of the current population. */
    public record Range(String start, String end) {}
    public record Numeric(String deviation, List<String> percentiles, boolean approximate) {}
}
