package dev.enzo.giacpe.alert.detection.infrastructure.web;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import dev.enzo.giacpe.videoanalysis.application.VideoAnalysisService;
import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import java.util.stream.Collectors;

@Component
class DetectionCredentials {

    private static final String BEARER = "Bearer ";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final Map<UUID, byte[]> cameraTokenHashes;
    private final VideoAnalysisService videoJobs;
    private final CameraRepository cameras;

    DetectionCredentials(DetectionCredentialProperties properties, VideoAnalysisService videoJobs,
                         CameraRepository cameras) {
        this.videoJobs = videoJobs;
        this.cameras = cameras;
        cameraTokenHashes = properties.cameraTokenHashes().entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                        entry -> HexFormat.of().parseHex(entry.getValue())));
    }

    Optional<UUID> authenticate(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return Optional.empty();
        }
        String token = authorization.substring(BEARER.length());
        if (!TOKEN.matcher(token).matches()) {
            return Optional.empty();
        }
        byte[] hash = sha256(token);
        var automatic = cameras.findAll().stream()
                .filter(camera -> camera.status() == CameraStatus.ACTIVE && camera.ingestionTokenHash() != null
                        && MessageDigest.isEqual(HexFormat.of().parseHex(camera.ingestionTokenHash()), hash))
                .map(camera -> camera.id()).findFirst();
        if (automatic.isPresent()) return automatic;
        return cameraTokenHashes.entrySet().stream()
                .filter(entry -> MessageDigest.isEqual(entry.getValue(), hash))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    Optional<UUID> authenticateForJob(String authorization, UUID jobId) {
        var camera = authenticate(authorization);
        if (camera.isPresent() || jobId == null || authorization == null
                || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return camera;
        }
        return videoJobs.authenticateJobToken(jobId, authorization.substring(BEARER.length()));
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }
}
