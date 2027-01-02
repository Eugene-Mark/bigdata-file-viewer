package org.eugene.ui;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

/** A snapshot of names only. Opening a folder never reads the records in its files. */
record FolderIndex(Entry root, int unreadable) {
    record Entry(Path path, List<Entry> children) {
        boolean directory() { return children != null; }

        String name() {
            return path.getFileName() == null ? path.toString() : path.getFileName().toString();
        }

        void collectParquet(List<Path> files) throws IOException {
            if (directory()) {
                for (var child : children) child.collectParquet(files);
            } else if (name().toLowerCase(Locale.ROOT).endsWith(".parquet")) {
                files.add(path);
            } else {
                throw new IOException("This folder contains " + name()
                        + ". Choose a folder containing only Parquet data files.");
            }
        }

        Entry matching(String lowerCaseQuery) {
            if (lowerCaseQuery.isEmpty()) return this;
            if (!directory()) return name().toLowerCase(Locale.ROOT).contains(lowerCaseQuery) ? this : null;
            var matches = children.stream().map(child -> child.matching(lowerCaseQuery))
                    .filter(Objects::nonNull).toList();
            return matches.isEmpty() ? null : new Entry(path, matches);
        }
    }

    static boolean supported(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".parquet") || lower.endsWith(".orc") || lower.endsWith(".avro");
    }

    static FolderIndex scan(Path folder) throws IOException {
        Path root = folder.toRealPath();
        if (!Files.isDirectory(root)) throw new NotDirectoryException(root.toString());
        var walker = new Scanner(root);
        Files.walkFileTree(root, walker);
        return new FolderIndex(walker.result, walker.unreadable);
    }

    private static final class Scanner extends SimpleFileVisitor<Path> {
        private static final Comparator<Entry> ORDER = Comparator.comparing(Entry::directory).reversed()
                .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::name);
        private final Path root;
        private final Deque<List<Entry>> stack = new ArrayDeque<>();
        private int unreadable;
        private Entry result;

        Scanner(Path root) { this.root = root; }

        private static void checkCancelled() throws InterruptedIOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        }

        private boolean skip(Path path) {
            String name = path.getFileName().toString();
            if (name.startsWith(".") || name.equals("_temporary") || name.startsWith("~$")) return true;
            try {
                return Files.isHidden(path);
            } catch (IOException e) {
                unreadable++;
                return true;
            }
        }

        @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
            checkCancelled();
            if (!dir.equals(root) && skip(dir)) return FileVisitResult.SKIP_SUBTREE;
            stack.push(new ArrayList<>());
            return FileVisitResult.CONTINUE;
        }

        @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
            checkCancelled();
            if (attrs.isRegularFile() && supported(file.getFileName().toString()) && !skip(file)) {
                stack.peek().add(new Entry(file, null));
            }
            return FileVisitResult.CONTINUE;
        }

        @Override public FileVisitResult visitFileFailed(Path path, IOException error) throws IOException {
            checkCancelled();
            if (path.equals(root)) throw error;
            unreadable++;
            return FileVisitResult.CONTINUE;
        }

        @Override public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
            checkCancelled();
            if (error != null) visitFileFailed(dir, error);
            var children = stack.pop();
            children.sort(ORDER);
            var entry = new Entry(dir, List.copyOf(children));
            if (stack.isEmpty()) result = entry;
            else if (!children.isEmpty()) stack.peek().add(entry);
            return FileVisitResult.CONTINUE;
        }
    }
}
