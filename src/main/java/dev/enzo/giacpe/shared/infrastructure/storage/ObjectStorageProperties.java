package dev.enzo.giacpe.shared.infrastructure.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "giacpe.object-storage")
public record ObjectStorageProperties(boolean enabled, String endpoint, String accessKey, String secretKey,
                                      String bucket) {
}
