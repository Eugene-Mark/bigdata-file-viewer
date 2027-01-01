package org.eugene.core.parquet.filter;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/** One-shot cancellation shared by a request and its JDBC calls. */
final class FilterTask {
    private static final Executor RETRY = CompletableFuture.delayedExecutor(10, TimeUnit.MILLISECONDS);
    private volatile boolean cancelled;
    private volatile Statement active;

    void check() {
        if (cancelled) throw new CancellationException();
    }

    synchronized void attach(Statement statement) {
        active = statement;
        if (cancelled) {
            active = null;
            throw new CancellationException();
        }
    }

    synchronized void detach() {
        active = null;
    }

    void cancel() {
        cancelled = true;
        if (active == null) return;
        // JDBC cancellation can block on a driver lock. Keep it off the UI thread.
        CompletableFuture.runAsync(this::interruptActive);
    }

    private synchronized void interruptActive() {
        if (active == null) return;
        try {
            active.cancel();
            // The driver can miss a cancellation between execution and streaming fetches.
            RETRY.execute(this::interruptActive);
        } catch (SQLException ignored) {
            // The row loop still checks the cancellation flag if the driver rejects the interrupt.
        }
    }
}
