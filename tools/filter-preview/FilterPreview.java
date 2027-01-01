import java.nio.file.Path;
import org.eugene.core.parquet.filter.DuckDbFilterEngine;

/** Smoke test the packaged driver without launching JavaFX. */
class FilterPreview {
    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException("Expected: path condition [page ...]");
        }
        try (var engine = new DuckDbFilterEngine(Path.of(args[0]))) {
            if (args.length == 2) {
                var preview = engine.preview(args[1]);
                System.out.printf("Preview rows: %d (limit %d)%n", preview.rows().size(), DuckDbFilterEngine.PREVIEW_ROWS);
                print(preview);
                return;
            }
            long start = System.nanoTime();
            var result = engine.index(args[1]);
            System.out.printf("Matches: %d, pages: %d, index: %.1f ms%n",
                    result.count(), result.pageCount(), (System.nanoTime() - start) / 1e6);
            for (int i = 2; i < args.length; i++) {
                long number = Long.parseLong(args[i]);
                start = System.nanoTime();
                var page = result.page(number);
                System.out.printf("Page %d: %d rows, read: %.1f ms%n",
                        number, page.rows().size(), (System.nanoTime() - start) / 1e6);
                print(page);
            }
        }
    }

    private static void print(DuckDbFilterEngine.Preview preview) {
        System.out.println(preview.columns());
        preview.rows().forEach(System.out::println);
    }
}
