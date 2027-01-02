package org.eugene.core.parquet.filter;

import org.eugene.controller.ParquetDataset;
import org.eugene.core.parquet.filter.DuckDbFilterEngine.Preview;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * One session per file. Create and call on the owner thread. The dispatcher must
 * enqueue callbacks on that same thread in FIFO order (e.g. Platform::runLater).
 * The worker alone owns the connection and bitmap. Closing never waits for JDBC.
 */
public final class FilterSession implements AutoCloseable {
    public enum State { IDLE, PREVIEWING, INDEXING, READY, PAGING, CANCELLED, FAILED, CLOSED }

    /** Number identifies the displayed page, zero when absent. Count is -1 until indexed. */
    public record Snapshot(State state, String expression, Preview page, long number,
                           long count, long pageCount, Exception error, ColumnSort sort) {
        public Snapshot(State state, String expression, Preview page, long number,
                        long count, long pageCount, Exception error) {
            this(state, expression, page, number, count, pageCount, error, null);
        }
    }

    private final Thread owner = Thread.currentThread();
    private final Path file;
    private final ParquetDataset dataset;
    private final Executor dispatcher;
    private final Consumer<Snapshot> listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        var thread = new Thread(r, "parquet-filter");
        thread.setDaemon(true);
        return thread;
    });
    private final CompletableFuture<Void> closed = new CompletableFuture<>();
    private FilterTask current;
    private Snapshot snapshot = empty(State.IDLE, "", null);

    // Only the session worker owns the result and connection.
    private DuckDbFilterEngine engine;
    private DuckDbFilterEngine.Result result;

    public FilterSession(Path file, Executor dispatcher, Consumer<Snapshot> listener) {
        this(file, null, dispatcher, listener);
    }

    public FilterSession(Path file, ParquetDataset dataset, Executor dispatcher,
                         Consumer<Snapshot> listener) {
        this.dataset = dataset;
        this.file = Objects.requireNonNull(file);
        this.dispatcher = Objects.requireNonNull(dispatcher);
        this.listener = Objects.requireNonNull(listener);
    }

    public Snapshot snapshot() {
        checkOwner();
        return snapshot;
    }

    public void apply(String expression) {
        apply(expression, null);
    }

    public void apply(String expression, ColumnSort sort) {
        checkOpen();
        Objects.requireNonNull(expression);
        FilterTask task = replace();
        worker.execute(() -> run(task, expression, sort, () -> {
            release();
            engine = new DuckDbFilterEngine(file, null, sort, dataset);
            if (sort != null) {
                result = engine.index(expression, task);
                publish(task, ready(expression, result.page(1, task), 1, sort));
                return;
            }
            Preview preview = engine.preview(expression, task);
            publish(task, new Snapshot(State.INDEXING, expression, preview, preview.rows().isEmpty() ? 0 : 1, -1, 0, null));
            result = engine.index(expression, task);
            publish(task, ready(expression, preview, 1, null));
        }));
        update(new Snapshot(State.PREVIEWING, expression, null, 0, -1, 0, null, sort));
    }

    /** A second jump supersedes a pending page read without rebuilding the index. */
    public void page(long number) {
        checkOpen();
        Snapshot last = snapshot;
        if (last.state != State.READY && last.state != State.PAGING) {
            throw new IllegalStateException("No completed filter index");
        }
        if (number < 1 || number > last.pageCount) throw new IllegalArgumentException("Page out of range");
        FilterTask task = replace();
        worker.execute(() -> run(task, last.expression, last.sort, () -> {
            Preview page = result.page(number, task);
            publish(task, ready(last.expression, page, number, last.sort));
        }));
        update(new Snapshot(State.PAGING, last.expression, last.page, last.number, last.count, last.pageCount, null, last.sort));
    }

    /** Discard the entire filter, including any completed index. The session remains reusable. */
    public void cancel() {
        checkOpen();
        if (current == null) {
            if (snapshot.state == State.FAILED) update(empty(State.CANCELLED, "", null));
            return;
        }
        current.cancel();
        current = null;
        discard(empty(State.CANCELLED, "", null));
    }

    private void discard(Snapshot next) {
        worker.execute(() -> {
            try {
                release();
            } catch (SQLException failure) {
                dispatcher.execute(() -> {
                    checkOwner();
                    if (snapshot == next) update(empty(State.FAILED, next.expression, failure));
                });
            }
        });
        update(next);
    }

    private FilterTask replace() {
        if (current != null) current.cancel();
        return current = new FilterTask();
    }

    @FunctionalInterface
    private interface Operation { void run() throws Exception; }

    private void run(FilterTask task, String expression, ColumnSort sort, Operation operation) {
        try {
            task.check();
            operation.run();
        } catch (LinkageError failure) {
            // Stop waiting even if the native driver fails to load.
            publish(task, new Snapshot(State.FAILED, expression, null, 0, -1, 0,
                    new IllegalStateException("Could not load the DuckDB filter runtime", failure), sort));
        } catch (Exception failure) {
            // Cancelling a page read leaves the index available for the next request.
            if (failure instanceof CancellationException) return;
            publish(task, new Snapshot(State.FAILED, expression, null, 0, -1, 0, failure, sort));
        }
    }

    private Snapshot ready(String expression, Preview page, long number, ColumnSort sort) {
        return new Snapshot(State.READY, expression, page, result.count() == 0 ? 0 : number,
                result.count(), result.pageCount(), null, sort);
    }

    private static Snapshot empty(State state, String expression, Exception error) {
        return new Snapshot(state, expression, null, 0, -1, 0, error);
    }

    private void publish(FilterTask task, Snapshot next) {
        dispatcher.execute(() -> {
            checkOwner();
            // Recheck on delivery because a newer request may have arrived while this callback was queued.
            if (current != task) return;
            if (next.state == State.FAILED) {
                current = null;
                discard(next);
            } else {
                update(next);
            }
        });
    }

    private void update(Snapshot next) {
        snapshot = next;
        listener.accept(next);
    }

    private void release() throws SQLException {
        result = null;
        var previous = engine;
        engine = null;
        if (previous != null) previous.close();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Wrong filter session thread");
    }

    private void checkOpen() {
        checkOwner();
        if (snapshot.state == State.CLOSED) throw new IllegalStateException("Filter session closed");
    }

    /** Completes after the worker has closed the file. Do not block the UI on this stage. */
    public CompletionStage<Void> closed() { return closed.minimalCompletionStage(); }

    @Override public void close() {
        checkOwner();
        if (snapshot.state == State.CLOSED) return;
        if (current != null) current.cancel();
        current = null;
        worker.execute(() -> {
            try {
                release();
                closed.complete(null);
            } catch (Exception | LinkageError failure) {
                closed.completeExceptionally(failure);
            }
        });
        worker.shutdown();
        update(empty(State.CLOSED, "", null));
    }
}
