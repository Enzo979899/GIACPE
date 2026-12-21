package dev.enzo.giacpe.alert.domain.model;

import java.time.Instant;
import java.util.UUID;

public record Alert(UUID id, UUID cameraId, Instant detectedAt, String detectionType,
                    Priority maxPriority, Status status, boolean evidenceAvailable, String aiReport) {

    public enum Status {
        PENDING, CONFIRMED, DISCARDED
    }

    public enum Priority {
        LOW, MEDIUM, HIGH
    }

    public record HistoryEntry(Instant occurredAt, String description) {}
}
