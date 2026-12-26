# Parquet reader benchmark

Compare three ways of consuming the same local file in Java 17. The runner starts a
fresh JVM for each file, scenario and repetition, one at a time. It uses the viewer's
reader and display conversion without opening JavaFX or writing to SQLite.

## Build and smoke test

From the repository root, install the viewer's shaded artifact locally first.
Repeat both builds after changing viewer code. Keep the benchmark JAR next to
its generated `lib/` directory.

```sh
mvn clean install
mvn -f tools/benchmark/pom.xml clean verify
./tools/benchmark/run.sh --file src/main/resources/sample.parquet --runs 1
```

Expect three successful runs with 24,000 rows each. The checksums for
`convert` and `materialize` should match.

## Working directory and reports

On macOS and Linux, invoke `run.sh` from any directory. The runner works in
`tools/benchmark`. Relative input paths (`--file`, `--dir`) resolve from the
directory where you invoked the script. Each invocation creates an ignored
`tools/benchmark/results/<timestamp>-<unique-id>/` containing `summary.csv`
and a diagnostics directory with one subdirectory per worker.

A relative `--output baseline.csv` writes to `tools/benchmark/results/baseline.csv`.
Absolute output paths are honored. Existing CSV files are never overwritten.
Run `./tools/benchmark/run.sh --help` to see the Java options.

For native Windows PowerShell, run the JAR directly from the repository root.
Direct JAR invocations resolve all relative paths from the current directory
and default to `results.csv`. Choose a fresh filename for each suite.

```powershell
java -jar tools/benchmark/target/benchmark.jar --file src/main/resources/sample.parquet --runs 1 --output tools/benchmark/results/smoke.csv
```

## Run an experiment

Use the [order generator](../data-generator/) with a fixed seed, schema and codec.
Keep the same input files across builds. For example, benchmark all local
Parquet files directly under a directory in lexical order.

```sh
./tools/benchmark/run.sh \
  --dir ~/datasets --heap 1g --timeout 180 --runs 3 \
  --output baseline.csv
```

Use the default worker heap limit (`-Xmx1g`, 1 GiB) for baseline comparisons.
Override `--heap` only for separate experiments.

Use exactly one of `--file` and `--dir`. Defaults for heap, timeout and runs are shown above. Use `--scenario` to select one path
or leave it at `all`.

| Scenario | Work per row |
| --- | --- |
| read-only | Decode a Parquet Group and count it. |
| convert | Also convert to the viewer's strings and consume their hash. |
| materialize | Also retain all converted rows in an ArrayList through the final sample. |

The two conversion paths share a checksum cost. Comparing them isolates the
effect of retaining rows. The read-only comparison also includes hashing.
All modes scan to EOF, including when the first 1,000 rows arrive quickly.

## Interpret the output

- Each CSV row represents one worker. The console median includes successful
  repetitions only. Report the success count alongside it.
- The monotonic clock starts immediately before creating the reader. It includes
  Hadoop initialization, opening the file, reading the footer, decoding and the
  selected consumer. It stops after reader close. Worker startup, table setup,
  rendering and analytics are outside this interval.
- `first_ns` and `first_1000_ns` measure arrival at the consumer after the
  scenario's work. Missing milestones stay blank. These are data preparation
  times. The current UI waits for the entire table before displaying a page.
- A sibling directory contains a subdirectory per run with stdout, stderr,
  `metrics.csv` and, on success, `result.properties`. Heap usage and cumulative
  GC deltas are sampled every 50 ms plus initial and final samples. The trace
  clock starts just before the read timer. GC time is the sum reported by
  supported collector MXBeans in milliseconds, not a pause histogram.
  Sampling can miss spikes. Heap excludes native memory and the OS page cache.
- A worker reporting OutOfMemoryError exits with code 42 (`OOM`). The timeout
  includes JVM startup and shutdown. The runner kills overdue workers
  (`TIMEOUT`). Other failures, including unexplained OS kills, are `ERROR`.
  Failed runs report the last available sample, which may be incomplete.
  The trace flushes every ten samples and at normal close. Later workers still
  run. CLI exit codes are 0 for success, 1 for a suite with failures and 2 for
  invalid arguments or setup I/O errors.
- No warm-up is performed. Each JVM starts fresh, while OS file caches remain
  uncontrolled. Record the Git revision, hardware, storage, generator command,
  JVM overrides and background activity when publishing results.

## Diagnostic runs

Run profiling separately from timed comparisons.

```sh
./tools/benchmark/run.sh \
  --file ~/datasets/order-1000MB.parquet --scenario materialize \
  --runs 1 --jfr --output profile.csv
```

`--jfr` requests a profile recording (`recording.jfr`) on JVM exit. A forced
kill may prevent a recording from finishing. On HotSpot, `--heap-dump-on-oom`
requests `heap.hprof` for a JVM heap failure. Allow at least the configured heap
size in free disk space per dump and extend the timeout for diagnostics.
Keep traces, logs and dumps local. They may contain paths and file contents.
