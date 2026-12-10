package dev.enzo.giacpe.alert.infrastructure.web.ingestion;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@ConfigurationProperties("giacpe.detection-ingestion")
record DetectionCredentialProperties(Map<UUID, String> cameraTokenHashes) {

    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

    DetectionCredentialProperties {
        cameraTokenHashes = cameraTokenHashes == null ? Map.of() : Map.copyOf(cameraTokenHashes);
        if (cameraTokenHashes.values().stream().anyMatch(hash -> !SHA256_HEX.matcher(hash).matches())
                || new HashSet<>(cameraTokenHashes.values()).size() != cameraTokenHashes.size()) {
            throw new IllegalArgumentException("Detection ingestion requires a distinct SHA-256 token hash per camera");
        }
    }
}
