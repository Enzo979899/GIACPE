package dev.enzo.giacpe.alert.domain.model;

import java.time.Instant;
import java.util.UUID;

public record DetectionEvent(UUID eventId, UUID situationId, Kind kind, long sequence,
                             UUID cameraId, UUID zoneId, String detectionType,
                             Alert.Priority priority, Instant detectedAt) {

    public enum Kind {
        INICIO, ACTUALIZACION, FIN_SEGUIMIENTO
    }
}
