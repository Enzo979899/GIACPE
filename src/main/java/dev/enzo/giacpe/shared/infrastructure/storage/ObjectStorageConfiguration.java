package dev.enzo.giacpe.shared.infrastructure.storage;

import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.ByteArrayInputStream;
import java.util.Optional;

@Configuration
@EnableConfigurationProperties(ObjectStorageProperties.class)
class ObjectStorageConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "giacpe.object-storage", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    BinaryObjectStorage minioObjectStorage(ObjectStorageProperties properties) {
        return new MinioBinaryObjectStorage(MinioClient.builder()
                .endpoint(properties.endpoint())
                .credentials(properties.accessKey(), properties.secretKey())
                .build(), properties.bucket());
    }

    private static final class MinioBinaryObjectStorage implements BinaryObjectStorage {
        private static final Logger LOG = LoggerFactory.getLogger(MinioBinaryObjectStorage.class);

        private final MinioClient client;
        private final String bucket;
        private boolean bucketReady;

        private MinioBinaryObjectStorage(MinioClient client, String bucket) {
            this.client = client;
            this.bucket = bucket;
        }

        @Override
        public synchronized boolean put(String key, String mediaType, byte[] content) {
            try {
                ensureBucket();
                client.putObject(PutObjectArgs.builder().bucket(bucket).object(key)
                        .contentType(mediaType).stream(new ByteArrayInputStream(content), content.length, -1).build());
                return true;
            } catch (Exception failure) {
                LOG.warn("Unable to store object {} in bucket {}", key, bucket, failure);
                return false;
            }
        }

        @Override
        public Optional<byte[]> get(String key) {
            try (var stream = client.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build())) {
                return Optional.of(stream.readAllBytes());
            } catch (Exception failure) {
                LOG.debug("Object {} is not available in bucket {}", key, bucket);
                return Optional.empty();
            }
        }

        @Override
        public boolean delete(String key) {
            try {
                client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
                return true;
            } catch (Exception failure) {
                LOG.warn("Unable to delete object {} from bucket {}", key, bucket, failure);
                return false;
            }
        }

        private void ensureBucket() throws Exception {
            if (bucketReady) return;
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            }
            bucketReady = true;
        }
    }
}
