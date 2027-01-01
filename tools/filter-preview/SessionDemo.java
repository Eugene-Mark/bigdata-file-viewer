import java.nio.file.Path;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.eugene.core.parquet.filter.FilterSession;

/** Simulate an owner event loop, replacing an in-flight filter after the preview. */
class SessionDemo {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Expected: file firstCondition replacementCondition");
        var events = new LinkedBlockingQueue<Runnable>();
        long start = System.nanoTime();
        var session = new FilterSession(Path.of(args[0]), events::add, event ->
                System.out.printf("%7.1f ms  %-11s  %s  rows=%s  page=%d%n",
                        (System.nanoTime() - start) / 1e6, event.state(), event.expression(),
                        event.count() < 0 ? "?" : event.count(), event.number()));
        try (session) {
            session.apply(args[1]);
            await(session, events, FilterSession.State.INDEXING);
            session.apply(args[2]);
            await(session, events, FilterSession.State.READY);
            if (!session.snapshot().expression().equals(args[2])) throw new AssertionError("Stale result");
            if (session.snapshot().pageCount() > 1) {
                session.page(session.snapshot().pageCount());
                await(session, events, FilterSession.State.READY);
            }
            session.cancel();
        }
        session.closed().toCompletableFuture().get(30, TimeUnit.SECONDS);
        System.out.println("Worker released the file.");
    }

    private static void await(FilterSession session, LinkedBlockingQueue<Runnable> events,
                              FilterSession.State target) throws Exception {
        while (session.snapshot().state() != target) {
            if (session.snapshot().error() != null) throw session.snapshot().error();
            Runnable action = events.poll(60, TimeUnit.SECONDS);
            if (action == null) throw new AssertionError("Timed out waiting for " + target);
            action.run();
        }
    }
}
