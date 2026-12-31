package dev.enzo.giacpe.shared.infrastructure.storage;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

@Component("videoAnalysisMinioObjectStorage")
@ConditionalOnProperty(name = "giacpe.storage.mode", havingValue = "object-storage")
class MinioObjectStorage implements ObjectStorage {
    private final MinioClient client;
    private final String bucket;
    private final boolean autoCreateBucket;

    MinioObjectStorage(
            @Value("${giacpe.object-storage.endpoint}") String endpoint,
            @Value("${giacpe.object-storage.access-key}") String accessKey,
            @Value("${giacpe.object-storage.secret-key}") String secretKey,
            @Value("${giacpe.object-storage.bucket}") String bucket,
            @Value("${giacpe.object-storage.auto-create-bucket:true}") boolean autoCreateBucket) {
        if (endpoint == null || endpoint.isBlank() || accessKey == null || accessKey.isBlank()
                || secretKey == null || secretKey.isBlank() || bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("MinIO requires endpoint, access key, secret key and bucket");
        }
        this.client = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).build();
        this.bucket = bucket;
        this.autoCreateBucket = autoCreateBucket;
    }

    @PostConstruct
    void ensureBucket() {
        try {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                if (!autoCreateBucket) throw new IllegalStateException("MinIO bucket does not exist: " + bucket);
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to initialise MinIO bucket " + bucket, exception);
        }
    }

    @Override
    public void put(String key, InputStream content, long size, String contentType) throws IOException {
        Objects.requireNonNull(content, "content");
        try {
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(key)
                    .stream(content, size, -1L)
                    .contentType(contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType)
                    .build());
        } catch (Exception exception) { throw io("Unable to store object " + key, exception); }
    }

    @Override
    public InputStream open(String key) throws IOException {
        try { return client.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build()); }
        catch (Exception exception) { throw io("Unable to open object " + key, exception); }
    }

    @Override
    public long size(String key) throws IOException {
        try { return client.statObject(StatObjectArgs.builder().bucket(bucket).object(key).build()).size(); }
        catch (Exception exception) { throw io("Unable to inspect object " + key, exception); }
    }

    @Override
    public void delete(String key) throws IOException {
        try { client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build()); }
        catch (Exception exception) { throw io("Unable to delete object " + key, exception); }
    }

    private static IOException io(String message, Exception exception) { return new IOException(message, exception); }
}
