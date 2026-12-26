package org.eugene.benchmark;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class MemorySampler implements AutoCloseable {
    private final MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
    private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
    private final ScheduledExecutorService timer =
            Executors.newSingleThreadScheduledExecutor();
    private final BufferedWriter trace;
    private final LongSupplier rows;
    private final long initialCount;
    private final long initialTime;
    private long peak;
    private long start;
    private boolean closed;
    private int samples;
    private IOException failure;

    MemorySampler(Path file, LongSupplier rows) throws IOException {
        this.rows = rows;
        trace = Files.newBufferedWriter(file);
        trace.write("elapsed_ns,rows,heap_bytes,peak_heap_bytes,gc_count,gc_ms\n");
        initialCount = count();
        initialTime = time();
    }

    private long count() {
        long total = 0;
        for (var gc : collectors) total += Math.max(0, gc.getCollectionCount());
        return total;
    }

    private long time() {
        long total = 0;
        for (var gc : collectors) total += Math.max(0, gc.getCollectionTime());
        return total;
    }

    void start() {
        start = System.nanoTime();
        sample();
        timer.scheduleAtFixedRate(this::sample, 50, 50, TimeUnit.MILLISECONDS);
    }

    private synchronized void sample() {
        if (closed || failure != null) return;
        long elapsed = System.nanoTime() - start;
        long used = memory.getHeapMemoryUsage().getUsed();
        peak = Math.max(peak, used);
        try {
            trace.write(elapsed + "," + rows.getAsLong() + "," + used + "," + peak + ","
                    + (count() - initialCount) + "," + (time() - initialTime) + "\n");
            if (samples++ % 10 == 0) trace.flush();
        } catch (IOException e) {
            failure = e;
        }
    }

    @Override
    public void close() throws IOException {
        timer.shutdownNow();
        synchronized (this) {
            try (trace) {
                sample();
                closed = true;
                if (failure != null) throw failure;
            }
        }
    }
}
