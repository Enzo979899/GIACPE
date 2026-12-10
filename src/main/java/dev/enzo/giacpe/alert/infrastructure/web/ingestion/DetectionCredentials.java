package dev.enzo.giacpe.alert.infrastructure.web.ingestion;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
class DetectionCredentials {

    private static final String BEARER = "Bearer ";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final Map<UUID, byte[]> cameraTokenHashes;

    DetectionCredentials(DetectionCredentialProperties properties) {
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
        return cameraTokenHashes.entrySet().stream()
                .filter(entry -> MessageDigest.isEqual(entry.getValue(), hash))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }
}
