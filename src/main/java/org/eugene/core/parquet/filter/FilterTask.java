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
        // JDBC cancel 可能等待驱动锁，不能占用 UI 线程。
        CompletableFuture.runAsync(this::interruptActive);
    }

    private synchronized void interruptActive() {
        if (active == null) return;
        try {
            active.cancel();
            // 驱动在 execute 和流式 fetch 之间可能忽略单次 cancel。
            RETRY.execute(this::interruptActive);
        } catch (SQLException ignored) {
            // 即使驱动拒绝中断，读行循环仍会检查 cancelled。
        }
    }
}
