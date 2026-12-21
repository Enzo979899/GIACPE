package dev.enzo.giacpe.alert.detection.ingestion.domain.model;

import dev.enzo.giacpe.alert.domain.model.Alert;
import java.time.Instant;
import java.util.UUID;

public record DetectionEvent(UUID eventId, UUID situationId, Kind kind, long sequence,
                             UUID cameraId, String detectionType,
                             Alert.Priority reportedPriority, Instant detectedAt, String endReason, boolean recovered,
                             String aiReport) {

    public enum Kind {
        INICIO, ACTUALIZACION, FIN_SEGUIMIENTO
    }
}
