package org.eugene.benchmark;

import org.eugene.benchmark.BenchmarkWorker.Scenario;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class BenchmarkRunner {
    private static final String USAGE = """
            java -jar benchmark.jar (--file FILE | --dir DIR)
              [--scenario all|read-only|convert|materialize] [--runs 3]
              [--heap 2g] [--timeout 180] [--output results.csv]
              [--jfr] [--heap-dump-on-oom]
            """;

    record Options(Path file, Path dir, List<Scenario> scenarios, int runs, String heap,
                   int timeout, Path output, boolean jfr, boolean dump) {
        static Options parse(String... args) {
            var values = new HashMap<String, String>();
            var flags = Set.of("--jfr", "--heap-dump-on-oom");
            var keys = Set.of("--file", "--dir", "--scenario", "--runs", "--heap", "--timeout", "--output");
            for (int i = 0; i < args.length; i++) {
                String key = args[i];
                if (values.containsKey(key)) throw new IllegalArgumentException("Duplicate option: " + key);
                if (flags.contains(key)) values.put(key, "true");
                else if (keys.contains(key) && i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    values.put(key, args[++i]);
                } else throw new IllegalArgumentException("Unknown option or missing value: " + key);
            }
            if (values.containsKey("--file") == values.containsKey("--dir")) {
                throw new IllegalArgumentException("Choose one of --file or --dir");
            }
            String heap = values.getOrDefault("--heap", "2g");
            int runs = Integer.parseInt(values.getOrDefault("--runs", "3"));
            int timeout = Integer.parseInt(values.getOrDefault("--timeout", "180"));
            if (!heap.matches("[1-9][0-9]*[mMgG]") || runs < 1 || timeout < 1) {
                throw new IllegalArgumentException("Use a positive heap in m/g, run count and timeout in seconds");
            }
            String name = values.getOrDefault("--scenario", "all");
            List<Scenario> scenarios = name.equals("all") ? List.of(Scenario.values())
                    : List.of(Scenario.valueOf(name.replace('-', '_').toUpperCase(Locale.ROOT)));
            return new Options(values.containsKey("--file") ? Path.of(values.get("--file")) : null,
                    values.containsKey("--dir") ? Path.of(values.get("--dir")) : null,
                    scenarios, runs, heap, timeout, Path.of(values.getOrDefault("--output", "results.csv")),
                    values.containsKey("--jfr"), values.containsKey("--heap-dump-on-oom"));
        }

        List<Path> inputs() throws IOException {
            if (file != null) {
                if (!Files.isRegularFile(file)) throw new IOException("Missing input: " + file);
                return List.of(file.toAbsolutePath());
            }
            try (var paths = Files.list(dir)) {
                var files = paths.filter(Files::isRegularFile)
                        .filter(p -> p.toString().toLowerCase(Locale.ROOT).endsWith(".parquet"))
                        .map(Path::toAbsolutePath).sorted().toList();
                if (files.isEmpty()) throw new IOException("No Parquet files in " + dir);
                return files;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (Arrays.asList(args).contains("--help")) {
            System.out.print(USAGE);
            return;
        }
        try {
            if (!run(Options.parse(args))) System.exit(1);
        } catch (IllegalArgumentException | IOException e) {
            System.err.println(e);
            System.err.print(USAGE);
            System.exit(2);
        }
    }

    private static boolean run(Options options) throws Exception {
        List<Path> files = options.inputs();
        Path output = options.output.toAbsolutePath();
        Files.createDirectories(output.getParent());
        int id = 0;
        int failed = 0;
        try (var csv = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW)) {
            Path root = Files.createTempDirectory(output.getParent(), output.getFileName() + ".runs-");
            System.out.println("Diagnostics: " + root);
            csv.write(BenchmarkResult.HEADER + "\n");
            for (Path file : files) {
                for (Scenario scenario : options.scenarios) {
                    var times = new ArrayList<Long>();
                    for (int i = 1; i <= options.runs; i++) {
                        Path dir = Files.createDirectory(root.resolve("run-" + ++id));
                        var result = launch(options, file, scenario, dir);
                        csv.write(result.csv(file, scenario, i, options) + "\n");
                        csv.flush();
                        System.out.printf("[%d] %s %s %s%n", id, file.getFileName(), scenario, result.status());
                        if (result.status().equals("SUCCESS")) times.add(result.loadNs());
                        else failed++;
                    }
                    if (!times.isEmpty()) {
                        times.sort(null);
                        double median = (times.get((times.size() - 1) / 2) + times.get(times.size() / 2)) / 2e6;
                        System.out.printf(Locale.ROOT, "Median %.2f ms (%d/%d successful)%n",
                                median, times.size(), options.runs);
                    }
                }
            }
        }
        System.out.printf("%d runs, %d failed. Results: %s%n", id, failed, output);
        return failed == 0;
    }

    private static BenchmarkResult launch(Options options, Path file, Scenario scenario, Path dir)
            throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String jar = Path.of(BenchmarkRunner.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toString();
        var cmd = new ArrayList<>(List.of(java, "-Xmx" + options.heap));
        if (options.jfr) cmd.add("-XX:StartFlightRecording=filename=recording.jfr,settings=profile,dumponexit=true");
        if (options.dump) cmd.addAll(List.of("-XX:+HeapDumpOnOutOfMemoryError", "-XX:HeapDumpPath=heap.hprof"));
        cmd.addAll(List.of("-cp", jar, BenchmarkWorker.class.getName(), file.toString(), scenario.name()));
        Process worker = new ProcessBuilder(cmd).directory(dir.toFile())
                .redirectOutput(dir.resolve("stdout.log").toFile())
                .redirectError(dir.resolve("stderr.log").toFile()).start();
        boolean completed;
        try {
            completed = worker.waitFor(options.timeout, TimeUnit.SECONDS);
        } finally {
            if (worker.isAlive()) {
                worker.destroyForcibly();
                worker.waitFor();
            }
        }
        return BenchmarkResult.read(dir, completed, worker.exitValue());
    }
}
