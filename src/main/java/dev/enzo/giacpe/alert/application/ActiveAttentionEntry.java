package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.domain.model.Alert;

import java.time.Instant;
import java.util.UUID;

public record ActiveAttentionEntry(UUID id, Type type, Status status, Alert.Priority maxPriority,
                                   Instant detectedAt, UUID cameraId, UUID zoneId, UUID responsibleOfficerId) {

    public enum Type { ALERT, INCIDENT }

    public enum Status { PENDING, OPEN, IN_PROGRESS }
}
