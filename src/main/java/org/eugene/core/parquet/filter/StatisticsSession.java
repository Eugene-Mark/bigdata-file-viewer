package org.eugene.core.parquet.filter;

import org.eugene.controller.ViewerRows;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Owner-thread requests and callbacks. Statistics never interrupt the grid's connection. */
public final class StatisticsSession implements AutoCloseable {
    private final Executor dispatcher;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(job -> {
        var thread = new Thread(job, "column-statistics");
        thread.setDaemon(true);
        return thread;
    });
    private FilterTask current;

    public StatisticsSession(Executor dispatcher) {
        this.dispatcher = dispatcher;
    }

    public void request(ViewerRows source, String column, String predicate, long expectedRows,
                        Consumer<ColumnStatistics> success, Consumer<Throwable> failure) {
        cancel();
        var task = new FilterTask();
        current = task;
        worker.execute(() -> {
            try {
                task.check();
                source.verifyUnchanged();
                ColumnStatistics stats;
                try (var db = new DuckDbFilterEngine(source.localFile())) {
                    stats = db.statistics(column, predicate, expectedRows, task);
                }
                source.verifyUnchanged();
                deliver(task, () -> success.accept(stats));
            } catch (Exception | LinkageError error) {
                deliver(task, () -> failure.accept(error));
            }
        });
    }

    private void deliver(FilterTask task, Runnable callback) {
        dispatcher.execute(() -> {
            if (current != task) return;
            current = null;
            callback.run();
        });
    }

    public void cancel() {
        if (current != null) current.cancel();
        current = null;
    }

    @Override public void close() {
        cancel();
        worker.shutdown();
    }
}
