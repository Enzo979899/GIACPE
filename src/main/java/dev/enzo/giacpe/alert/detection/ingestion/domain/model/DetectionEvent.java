package dev.enzo.giacpe.alert.detection.ingestion.domain.model;

import dev.enzo.giacpe.alert.domain.model.Alert;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

public record DetectionEvent(UUID eventId, UUID situationId, Kind kind, long sequence,
                             UUID cameraId, String detectionType,
                             Alert.Priority reportedPriority, Instant detectedAt, String endReason, boolean recovered,
                             String aiReport) {

    public enum Kind {
        INICIO, ACTUALIZACION, FIN_SEGUIMIENTO
    }

    public boolean samePayloadExceptAiReport(DetectionEvent other) {
        return other != null
                && Objects.equals(eventId, other.eventId)
                && Objects.equals(situationId, other.situationId)
                && kind == other.kind
                && sequence == other.sequence
                && Objects.equals(cameraId, other.cameraId)
                && Objects.equals(detectionType, other.detectionType)
                && reportedPriority == other.reportedPriority
                && Objects.equals(detectedAt, other.detectedAt)
                && Objects.equals(endReason, other.endReason)
                && recovered == other.recovered;
    }

    public static String aiReportFingerprint(String report) {
        if (report == null) return null;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(report.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }
}
