package org.eugene.core.common;

import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.services.s3.model.AmazonS3Exception;
import com.sun.net.httpserver.HttpServer;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class AWSS3ReaderTest {
    private AWSS3Reader.Request request(String endpoint, boolean pathStyle) {
        return new AWSS3Reader.Request("orders", "daily/a b.parquet", "eu-west-1",
                endpoint, pathStyle, new BasicAWSCredentials("test-key", "test-secret"));
    }

    @Test public void endpointMustBeAnHttpOrigin() {
        for (String valid : new String[]{"", "  ", "https://storage.example.org/",
                "http://localhost:9000", "http://[::1]:9000"}) {
            assertTrue(valid, AWSS3Reader.validEndpoint(valid));
        }
        for (String invalid : new String[]{"localhost:9000", "s3://orders", "https:/", "http://:9000",
                "https://user:pass@host", "https://host/bucket", "http://host:65536",
                "https://host?query", "https://host#fragment", "http://bad host"}) {
            assertFalse(invalid, AWSS3Reader.validEndpoint(invalid));
        }
    }

    @Test public void awsDefaultsAndCustomAddressing() {
        assertAddress("", false, "orders.s3.eu-west-1.amazonaws.com", "/daily/a b.parquet");
        assertAddress("https://storage.example.org", false, "orders.storage.example.org", "/daily/a b.parquet");
        assertAddress("https://storage.example.org", true, "storage.example.org", "/orders/daily/a b.parquet");
    }

    private void assertAddress(String endpoint, boolean pathStyle, String host, String path) {
        var request = request(endpoint, pathStyle);
        var client = AWSS3Reader.client(request);
        try {
            var url = client.getUrl(request.bucket(), request.key());
            assertEquals(host, url.getHost());
            assertEquals(path, java.net.URI.create(url.toString()).getPath());
        } finally {
            client.shutdown();
        }
    }

    @Test public void downloadsSignedPathStyleObjectAndPropagatesErrors() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var authorization = new AtomicReference<String>();
        byte[] data = Files.readAllBytes(java.nio.file.Path.of("docs/samples/orders-nested.parquet"));
        server.createContext("/", exchange -> {
            try (exchange) {
                if (!"GET".equals(exchange.getRequestMethod())
                        || !"/orders/daily/a%20b.parquet".equals(exchange.getRequestURI().getRawPath())) {
                    exchange.sendResponseHeaders(404, -1);
                } else if (authorization.getAndSet(exchange.getRequestHeaders().getFirst("Authorization")) == null) {
                    exchange.sendResponseHeaders(200, data.length);
                    exchange.getResponseBody().write(data);
                } else {
                    exchange.sendResponseHeaders(403, -1);
                }
            }
        });
        server.start();
        try {
            var request = request("http://127.0.0.1:" + server.getAddress().getPort() + "/", true);
            var file = java.nio.file.Path.of(AWSS3Reader.read(request).toString());
            try {
                assertArrayEquals(data, Files.readAllBytes(file));
                assertTrue(authorization.get().contains("/eu-west-1/s3/aws4_request"));
            } finally {
                Files.deleteIfExists(file);
            }
            var error = assertThrows(AmazonS3Exception.class, () -> AWSS3Reader.read(request));
            assertEquals(403, error.getStatusCode());
        } finally {
            server.stop(0);
        }
    }
}
