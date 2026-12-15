package dev.enzo.giacpe.alert.casehistory.application;

import dev.enzo.giacpe.alert.domain.model.Alert.Priority;

import java.time.Instant;
import java.util.UUID;

public record ArchiveCase(UUID id, UUID alertId, Type type, Status status, Instant detectedAt,
                          String detectionType, Priority maxPriority, Instant archivedAt) {

    public enum Type { ALERT, INCIDENT }

    public enum Status { PENDING, CONFIRMED, DISCARDED, OPEN, IN_PROGRESS, RESOLVED }
}
