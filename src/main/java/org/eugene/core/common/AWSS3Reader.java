package org.eugene.core.common;

import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder.EndpointConfiguration;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import org.apache.hadoop.fs.Path;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

public final class AWSS3Reader {
    public record Request(String bucket, String key, String region, String endpoint,
                          boolean pathStyle, BasicAWSCredentials credentials) {}

    public static boolean validEndpoint(String endpoint) {
        if (endpoint.isBlank()) return true;
        try {
            URI uri = URI.create(endpoint.strip());
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getPort() != 0 && uri.getPort() <= 65535 && !uri.getAuthority().endsWith(":")
                    && uri.getQuery() == null && uri.getFragment() == null
                    && (uri.getPath().isEmpty() || uri.getPath().equals("/"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static AmazonS3 client(Request request) {
        String endpoint = request.endpoint().strip();
        if (!validEndpoint(endpoint)) throw new IllegalArgumentException("Invalid S3 endpoint");
        var builder = AmazonS3ClientBuilder.standard()
                .withCredentials(new AWSStaticCredentialsProvider(request.credentials()))
                .withPathStyleAccessEnabled(request.pathStyle());
        if (endpoint.isEmpty()) {
            builder.withRegion(request.region());
        } else {
            builder.withEndpointConfiguration(new EndpointConfiguration(endpoint, request.region()));
        }
        return builder.build();
    }

    public static Path read(Request request) throws IOException {
        String key = request.key().toLowerCase(Locale.ROOT);
        String suffix = key.endsWith(".orc") ? ".orc" : key.endsWith(".avro") ? ".avro" : ".parquet";
        AmazonS3 s3 = client(request);
        try {
            var tmp = Files.createTempFile("viewer-temp-", suffix);
            try (var object = s3.getObject(request.bucket(), request.key())) {
                Files.copy(object.getObjectContent(), tmp, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(tmp);
                throw e;
            }
            tmp.toFile().deleteOnExit();
            return new Path(tmp.toString());
        } finally {
            s3.shutdown();
        }
    }
}
