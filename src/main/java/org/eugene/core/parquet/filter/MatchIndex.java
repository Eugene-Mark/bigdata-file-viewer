package org.eugene.core.parquet.filter;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Sparse directory of 64K-row bitmaps. Row numbers and result ranks are zero-based. */
final class MatchIndex {
    private static final int SHIFT = 16;
    private record Block(long base, long firstRank, long[] words) {}
    private final List<Block> blocks = new ArrayList<>();
    private long count;

    static final class Builder {
        private final TreeMap<Long, long[]> directory = new TreeMap<>();
        private long base = -1;
        private long[] words;

        void add(long row) {
            if (row < 0) throw new IllegalArgumentException("Negative file row");
            long start = (row >>> SHIFT) << SHIFT;
            if (start != base) {
                base = start;
                words = directory.computeIfAbsent(base, key -> new long[1 << (SHIFT - 6)]);
            }
            words[(int) (row - base) >>> 6] |= 1L << (row & 63);
        }

        MatchIndex build() {
            return build(new FilterTask());
        }

        MatchIndex build(FilterTask task) {
            var index = new MatchIndex();
            directory.forEach((start, bits) -> {
                task.check();
                index.blocks.add(new Block(start, index.count, bits));
                for (long word : bits) index.count += Long.bitCount(word);
            });
            directory.clear();
            base = -1;
            words = null;
            return index;
        }
    }

    long count() { return count; }

    long[] rows(long rank, int limit) {
        if (rank < 0 || limit < 0) throw new IllegalArgumentException("Negative rank or limit");
        if (rank >= count || limit == 0) return new long[0];
        long[] result = new long[(int) Math.min(count - rank, limit)];
        // Jump to the block containing the first requested match.
        int low = 0, high = blocks.size();
        while (low + 1 < high) {
            int mid = (low + high) >>> 1;
            if (blocks.get(mid).firstRank <= rank) low = mid;
            else high = mid;
        }
        long skip = rank - blocks.get(low).firstRank;
        int n = 0;
        for (int b = low; n < result.length; b++) {
            Block block = blocks.get(b);
            for (int i = 0; i < block.words.length && n < result.length; i++) {
                long bits = block.words[i];
                int size = Long.bitCount(bits);
                if (skip >= size) {
                    skip -= size;
                    continue;
                }
                while (bits != 0 && n < result.length) {
                    if (skip > 0) skip--;
                    else result[n++] = block.base + 64L * i + Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1;
                }
            }
        }
        return result;
    }
}
