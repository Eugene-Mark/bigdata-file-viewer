package org.eugene.core.parquet;

/** Only these enum names may be inserted into a DuckDB COPY statement. */
public enum ParquetCompression {
    SNAPPY("Snappy"), ZSTD("Zstandard (ZSTD)"), GZIP("GZIP"), UNCOMPRESSED("Uncompressed");

    private final String label;

    ParquetCompression(String label) { this.label = label; }

    @Override public String toString() { return label; }
}
