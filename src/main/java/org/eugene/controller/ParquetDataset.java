package org.eugene.controller;

import org.eugene.core.parquet.ParquetReader;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.PrimitiveType;
import org.apache.parquet.schema.Types;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Immutable manifest shared by browsing, queries and exports. Never re-glob an open dataset. */
public final class ParquetDataset {
    public record Part(Path file, String relative, ParquetPages pages, long start, List<String> extras) {}
    public record Partition(String name, int depth) {}
    public record Skipped(Path path, String reason) {}

    private final Path root;
    private final List<Part> parts;
    private final List<Skipped> skipped;
    private final List<Partition> partitions;
    private final MessageType schema;
    private final String sourceColumn;
    private final long[] ends;
    private final long bytes;

    public ParquetDataset(Path directory, List<Path> paths) throws IOException {
        root = directory.toRealPath();
        var valid = new ArrayList<Part>();
        var failures = new ArrayList<Skipped>();
        MessageType physical = null;
        List<Partition> keys = null;
        long offset = 0, length = 0;
        var ordered = new TreeMap<String, Path>();
        for (Path input : paths) {
            Path path = input.toAbsolutePath().normalize();
            if (!path.startsWith(root) || !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".parquet")) {
                throw new IOException("Expected only Parquet files under " + root + ". Found " + path);
            }
            String relative = root.relativize(path).toString().replace(java.io.File.separatorChar, '/');
            if (ordered.put(relative, path) != null) throw new IOException("Duplicate file: " + path);
        }
        var conf = new ParquetReader().getConfiguration();
        for (var item : ordered.entrySet()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            Path file = item.getValue();
            String relative = item.getKey();
            ParquetPages pages;
            try {
                if (!file.equals(file.toRealPath()) || !Files.isRegularFile(file)) throw new IOException("Not a regular file");
                pages = new ParquetPages(new org.apache.hadoop.fs.Path(file.toUri()), conf);
            } catch (IOException | RuntimeException error) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                failures.add(new Skipped(file, error.getMessage()));
                continue;
            }
            if (physical == null) physical = pages.schema();
            if (!physical.getFields().equals(pages.schema().getFields())) {
                throw new IOException("Schema mismatch in " + relative + " compared with " + valid.get(0).relative()
                        + ". All files must have the same columns, types and order.");
            }
            var layout = new ArrayList<Partition>();
            var extras = new ArrayList<String>();
            Path local = root.relativize(file);
            for (int i = 0; i < local.getNameCount() - 1; i++) {
                String segment = local.getName(i).toString();
                int eq = segment.indexOf('=');
                if (eq <= 0) continue;
                layout.add(new Partition(segment.substring(0, eq), i));
                String value = segment.substring(eq + 1);
                extras.add(value.equals("__HIVE_DEFAULT_PARTITION__") ? null : value);
            }
            if (keys == null) keys = layout;
            if (!keys.equals(layout)) throw new IOException("Inconsistent Hive partition layout in " + relative);
            extras.add(relative);
            valid.add(new Part(file, relative, pages, offset, Collections.unmodifiableList(extras)));
            offset = Math.addExact(offset, pages.layout().rows());
            length = Math.addExact(length, pages.layout().source().length());
        }
        if (valid.isEmpty()) throw new IOException("No readable Parquet files in " + root
                + (failures.isEmpty() ? "" : ". Failed to read " + failures.get(0).path()));
        parts = List.copyOf(valid);
        skipped = List.copyOf(failures);
        partitions = List.copyOf(keys);
        bytes = length;
        ends = parts.stream().mapToLong(p -> p.start() + p.pages().layout().rows()).toArray();
        var fields = new ArrayList<>(physical.getFields());
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var field : fields) {
            if (!names.add(field.getName())) throw new IOException("Ambiguous column: " + field.getName());
        }
        for (var key : partitions) {
            if (!names.add(key.name())) throw new IOException("Conflicting Hive partition column: " + key.name());
            fields.add(text(key.name()));
        }
        String column = "Source File";
        while (names.contains(column)) column += "_";
        sourceColumn = column;
        fields.add(text(column));
        schema = new MessageType(physical.getName(), fields);
    }

    private static PrimitiveType text(String name) {
        return Types.optional(PrimitiveType.PrimitiveTypeName.BINARY).as(LogicalTypeAnnotation.stringType()).named(name);
    }

    public Path root() { return root; }
    public String name() { return root.getFileName() == null ? root.toString() : root.getFileName().toString(); }
    public List<Part> parts() { return parts; }
    public List<Skipped> skipped() { return skipped; }
    public List<Partition> partitions() { return partitions; }
    public String sourceColumn() { return sourceColumn; }
    public MessageType schema() { return schema; }
    public long bytes() { return bytes; }
    public long size() { return ends[ends.length - 1]; }
    public Part part(long row) { return parts.get(ParquetPages.groupAt(ends, row)); }

    interface Consumer { void accept(Group row, List<String> extras) throws IOException; }

    void scan(long offset, long count, Consumer sink) throws IOException {
        if (offset < 0 || offset > size() || count < 0) throw new IllegalArgumentException("Invalid page range");
        long remaining = Math.min(count, size() - offset);
        while (remaining > 0) {
            Part part = part(offset);
            long local = offset - part.start();
            long take = Math.min(remaining, part.pages().layout().rows() - local);
            part.pages().scan(local, take, row -> sink.accept(row, part.extras()));
            remaining -= take;
            offset += take;
        }
    }

    public void verify() throws IOException {
        for (var part : parts) verify(part);
    }

    public void verify(Part part) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        var source = part.pages().layout().source();
        var attrs = Files.readAttributes(part.file(), java.nio.file.attribute.BasicFileAttributes.class);
        if (attrs.size() != source.length() || attrs.lastModifiedTime().toMillis() != source.modified()
                || !part.file().equals(part.file().toRealPath())) {
            throw new IOException("Dataset changed. Reopen it before continuing: " + part.relative());
        }
    }
}
