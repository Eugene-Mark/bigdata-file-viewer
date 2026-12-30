package org.eugene.core.common;

import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.services.s3.model.AmazonS3Exception;
import org.eugene.controller.ParquetPages;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.Assert.*;

/** Run explicitly with -Dtest=MinioIT against a disposable local MinIO server. */
public class MinioIT {
    @Test public void openParquetThroughMinio() throws Exception {
        String bucket = "bdf-test-" + UUID.randomUUID();
        String key = "daily/nested orders.parquet";
        int port = Integer.parseInt(System.getProperty("minio.port", "9000"));
        String endpoint = "http://127.0.0.1:" + port;
        String access = System.getenv("MINIO_ROOT_USER");
        String secret = System.getenv("MINIO_ROOT_PASSWORD");
        assertNotNull("Set MINIO_ROOT_USER for the local test server", access);
        assertNotNull("Set MINIO_ROOT_PASSWORD for the local test server", secret);
        var credentials = new BasicAWSCredentials(access, secret);
        var request = new AWSS3Reader.Request(bucket, key, "us-east-1", endpoint, true, credentials);
        var sample = Path.of("docs/samples/orders-nested.parquet");
        var client = AWSS3Reader.client(request);
        try {
            client.createBucket(bucket);
            try {
                client.putObject(bucket, key, sample.toFile());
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

                var denied = new AWSS3Reader.Request(bucket, key, "us-east-1", endpoint, true,
                        new BasicAWSCredentials(access, secret + "-invalid"));
                assertEquals(403, assertThrows(AmazonS3Exception.class,
                        () -> AWSS3Reader.read(denied)).getStatusCode());
                var missing = new AWSS3Reader.Request(bucket, "missing.parquet", "us-east-1", endpoint, true, credentials);
                assertEquals(404, assertThrows(AmazonS3Exception.class,
                        () -> AWSS3Reader.read(missing)).getStatusCode());
            } finally {
                client.deleteObject(bucket, key);
                client.deleteBucket(bucket);
            }
        } finally {
            client.shutdown();
        }
    }
}
