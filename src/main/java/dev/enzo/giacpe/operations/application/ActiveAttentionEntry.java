package dev.enzo.giacpe.operations.application;

import java.time.Instant;
import java.util.UUID;

public record ActiveAttentionEntry(UUID id, Type type, Status status, Priority maxPriority,
                                   Instant detectedAt, UUID cameraId, UUID zoneId, UUID responsibleOfficerId) {

    public enum Priority { LOW, MEDIUM, HIGH }

    public enum Type { ALERT, INCIDENT }

    public enum Status { PENDING, OPEN, IN_PROGRESS }
}
