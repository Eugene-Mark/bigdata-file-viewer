package org.eugene.core.common;

import com.amazonaws.auth.BasicAWSCredentials;
import org.eugene.controller.ParquetPages;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;

/** See integration-tests/README.md for the disposable MinIO environment. */
public class MinioIT {
    @Test public void openParquetThroughMinio() throws Exception {
        String bucket = "bdf-samples";
        String key = "daily/orders-nested.parquet";
        int port = Integer.parseInt(System.getProperty("minio.port", "19047"));
        String endpoint = "http://127.0.0.1:" + port;
        String access = "bdf-local-test";
        String secret = System.getenv().getOrDefault("BDF_MINIO_PASSWORD", "bdf-local-only");
        var credentials = new BasicAWSCredentials(access, secret);
        var request = new AWSS3Reader.Request(bucket, key, "us-east-1", endpoint, true, credentials);
        var sample = Path.of("../docs/samples/orders-nested.parquet");
        var download = AWSS3Reader.read(request);
        try {
            assertEquals(-1L, Files.mismatch(sample, Path.of(download.toString())));
            var pages = new ParquetPages(download);
            assertEquals(7, pages.schema().getFieldCount());
            assertEquals(24, pages.layout().rows());
            assertEquals("71001", pages.read(0, 1).get(0).get(0));
        } finally {
            Files.deleteIfExists(Path.of(download.toString()));
        }
    }
}
