import java.nio.file.Path;
import org.eugene.core.parquet.filter.DuckDbFilterEngine;

/** Smoke test the packaged driver and preview API without launching JavaFX. */
class FilterPreview {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("Expected a local Parquet path and a quoted condition without WHERE");
        }
        try (var engine = new DuckDbFilterEngine(Path.of(args[0]))) {
            var preview = engine.preview(args[1]);
            System.out.printf("Preview rows: %d (limit %d)%n", preview.rows().size(), DuckDbFilterEngine.PREVIEW_ROWS);
            System.out.println(preview.columns());
            preview.rows().forEach(System.out::println);
        }
    }
}
