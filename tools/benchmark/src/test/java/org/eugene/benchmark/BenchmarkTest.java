package org.eugene.benchmark;

import org.eugene.benchmark.BenchmarkRunner.Options;
import org.eugene.benchmark.BenchmarkWorker.Scenario;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class BenchmarkTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void selectsOnlyParquetInStableOrder() throws Exception {
        Path b = temp.newFile("b.PARQUET").toPath();
        Path a = temp.newFile("a.parquet").toPath();
        temp.newFile("not.parquet.csv");
        var options = Options.parse("--dir", temp.getRoot().toString(), "--scenario", "read-only", "--jfr");
        assertEquals(List.of(a, b), options.inputs());
        assertEquals(List.of(Scenario.READ_ONLY), options.scenarios());
        assertTrue(options.jfr());
        assertEquals(3, options.runs());
    }

    @Test public void defaultsToOneGiBAndAllowsExplicitOverrides() {
        assertEquals("1g", Options.parse("--file", "test.parquet").heap());
        assertEquals("512m", Options.parse("--file", "test.parquet", "--heap", "512m").heap());
    }

    @Test public void rejectsInvalidInputs() {
        for (String args : List.of("--file a --dir b", "--file a --runs 0", "--file a --timeout -1",
                "--file a --heap huge", "--file a --scenario typo", "--dir", "--jfr")) {
            assertThrows(IllegalArgumentException.class, () -> Options.parse(args.split(" ")));
        }
    }

    @Test public void failureRetainsLastCompleteSample() throws Exception {
        Path dir = temp.newFolder().toPath();
        Files.writeString(dir.resolve("metrics.csv"), "header\n1,0,10,10,0,0\n2,9,8,10,2,1\n3,10,9,");
        var oom = BenchmarkResult.read(dir, true, BenchmarkWorker.OOM_EXIT);
        assertEquals("OOM", oom.status());
        assertEquals("9", oom.fields().getProperty("rows"));
        assertEquals("10", oom.fields().getProperty("peak"));
        assertNull(oom.fields().getProperty("load_ns"));
        assertEquals("TIMEOUT", BenchmarkResult.read(dir, false, 137).status());
        assertEquals("ERROR", BenchmarkResult.read(dir, true, 137).status());
        assertEquals("ERROR", BenchmarkResult.read(dir, true, 0).status());
    }

    @Test public void allWorkersReadTheSameSample() throws Exception {
        Path sample = Path.of("../../src/main/resources/sample.parquet").toAbsolutePath();
        String checksum = null;
        for (Scenario scenario : Scenario.values()) {
            Path dir = temp.newFolder().toPath();
            Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Xmx256m", "-cp", System.getProperty("surefire.test.class.path"),
                    BenchmarkWorker.class.getName(), sample.toString(), scenario.name())
                    .directory(dir.toFile()).inheritIO().start();
            try {
                assertTrue(p.waitFor(60, TimeUnit.SECONDS));
                var result = BenchmarkResult.read(dir, true, p.exitValue());
                assertEquals("SUCCESS", result.status());
                assertEquals("24000", result.fields().getProperty("rows"));
                assertTrue(Long.parseLong(result.fields().getProperty("peak")) > 0);
                assertTrue(Long.parseLong(result.fields().getProperty("first_1000_ns")) <= result.loadNs());
                if (scenario == Scenario.CONVERT) checksum = result.fields().getProperty("checksum");
                if (scenario == Scenario.MATERIALIZE) {
                    assertNotNull(checksum);
                    assertEquals(checksum, result.fields().getProperty("checksum"));
                }
            } finally {
                if (p.isAlive()) p.destroyForcibly().waitFor();
            }
        }
    }
}
