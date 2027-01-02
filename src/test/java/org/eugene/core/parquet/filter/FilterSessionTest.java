package org.eugene.core.parquet.filter;

import org.duckdb.DuckDBDriver;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Proxy;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.eugene.core.parquet.filter.FilterSession.State.*;
import static org.junit.Assert.*;

public class FilterSessionTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
    private final List<FilterSession.State> states = new ArrayList<>();
    private FilterSession session;

    @Before public void open() throws Exception {
        var file = temp.getRoot().toPath().resolve("orders.parquet");
        try (var db = new DuckDBDriver().connect("jdbc:duckdb:", new Properties());
             var stmt = db.createStatement()) {
            stmt.execute("COPY (SELECT i AS id FROM range(10000) t(i)) TO '"
                    + file.toString().replace("'", "''") + "' (FORMAT PARQUET)");
        }
        session = new FilterSession(file, queue::add, event -> states.add(event.state()));
    }

    @After public void close() throws Exception {
        if (session != null) {
            session.close();
            session.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    private Runnable next() throws Exception {
        Runnable action = queue.poll(10, TimeUnit.SECONDS);
        assertNotNull("Missing event after " + states, action);
        return action;
    }

    private void await(FilterSession.State state) throws Exception {
        while (session.snapshot().state() != state) {
            if (session.snapshot().error() != null) throw session.snapshot().error();
            next().run();
        }
    }

    @Test public void previewsThenIndexesAndSupersedesPageReads() throws Exception {
        assertEquals(IDLE, session.snapshot().state());
        session.apply("id < 205");
        assertThrows(IllegalStateException.class, () -> session.page(1));
        await(INDEXING);
        assertEquals(-1, session.snapshot().count());
        var first = session.snapshot().page();
        assertEquals(100, first.rows().size());
        await(READY);
        assertSame(first, session.snapshot().page());
        assertEquals(205, session.snapshot().count());
        assertEquals(3, session.snapshot().pageCount());
        assertThrows(IllegalArgumentException.class, () -> session.page(4));
        session.page(2);
        Runnable oldPage = next();
        session.page(3);
        oldPage.run();
        assertEquals(PAGING, session.snapshot().state());
        await(READY);
        assertEquals(3, session.snapshot().number());
        assertEquals(5, session.snapshot().page().rows().size());
        assertEquals(List.of("200"), session.snapshot().page().rows().get(0));
        assertEquals(List.of(PREVIEWING, INDEXING, READY, PAGING, PAGING, READY), states);
    }

    @Test public void ignoresBothQueuedEventsAfterReplacement() throws Exception {
        session.apply("TRUE");
        Runnable preview = next(), ready = next();
        session.apply("id = 888");
        preview.run();
        ready.run();
        assertEquals(List.of(PREVIEWING, PREVIEWING), states);
        await(READY);
        assertEquals(List.of(List.of("888")), session.snapshot().page().rows());
    }

    @Test public void cancelsAndReusesAfterFailureOrNoMatches() throws Exception {
        session.apply("TRUE");
        await(INDEXING);
        session.cancel();
        session.cancel();
        assertNull(session.snapshot().page());
        assertEquals(CANCELLED, session.snapshot().state());
        session.apply("missing > 1");
        await(FAILED);
        assertNotNull(session.snapshot().error());
        session.cancel();
        assertEquals(CANCELLED, session.snapshot().state());
        session.apply("FALSE");
        await(READY);
        assertEquals(0, session.snapshot().count());
        assertEquals(0, session.snapshot().pageCount());
        assertNull(session.snapshot().error());
        session.apply("id=2");
        await(READY);
        assertEquals(1, session.snapshot().count());
    }

    @Test public void closeDiscardsPendingCallbacksAndRejectsNewWork() throws Exception {
        session.apply("TRUE");
        Runnable pending = next();
        close();
        pending.run();
        queue.forEach(Runnable::run);
        assertEquals(List.of(PREVIEWING, CLOSED), states);
        assertNull(session.snapshot().page());
        assertThrows(IllegalStateException.class, () -> session.apply("TRUE"));
        assertThrows(IllegalStateException.class, () -> session.page(1));
    }

    @Test public void interruptsAttachedStatementAndRejectsCancelledWork() throws Exception {
        var interrupted = new CountDownLatch(1);
        Statement statement = (Statement) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Statement.class}, (proxy, method, args) -> {
                    if (method.getName().equals("cancel")) interrupted.countDown();
                    return null;
                });
        var task = new FilterTask();
        task.attach(statement);
        try {
            task.cancel();
            assertTrue(interrupted.await(5, TimeUnit.SECONDS));
        } finally {
            task.detach();
        }
        assertThrows(CancellationException.class, task::check);
        assertThrows(CancellationException.class, () -> task.attach(statement));
        var builder = new MatchIndex.Builder();
        builder.add(1);
        assertThrows(CancellationException.class, () -> builder.build(task));
    }

    @Test public void sortsWholeFileAndSupersedesQueuedPages() throws Exception {
        var asc = ColumnSort.next(null, "id");
        var desc = ColumnSort.next(asc, "id");
        assertNull(ColumnSort.next(desc, "id"));
        assertEquals(new ColumnSort("other", false), ColumnSort.next(desc, "other"));
        session.apply("", desc);
        await(READY);
        assertEquals(10000, session.snapshot().count());
        assertEquals("9999", session.snapshot().page().rows().get(0).get(0));
        session.page(100);
        await(READY);
        assertEquals("0", session.snapshot().page().rows().get(99).get(0));
        session.page(2);
        var stale = next();
        session.apply("id < 205", asc);
        stale.run();
        await(READY);
        assertEquals(asc, session.snapshot().sort());
        assertEquals(205, session.snapshot().count());
        session.page(3);
        await(READY);
        assertEquals("204", session.snapshot().page().rows().get(4).get(0));
        session.apply("FALSE", desc);
        await(READY);
        assertEquals(0, session.snapshot().count());
        session.apply("", desc);
        session.cancel();
        session.apply("id = 7");
        await(READY);
        assertNull(session.snapshot().sort());
        assertEquals("7", session.snapshot().page().rows().get(0).get(0));
    }
}
