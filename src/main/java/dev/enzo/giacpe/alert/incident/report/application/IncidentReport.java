package dev.enzo.giacpe.alert.incident.report.application;

import java.time.Instant;
import java.util.UUID;

public record IncidentReport(UUID incidentId, UUID authorId, String content, Instant completedAt) {

    public enum Status {
        PENDING, COMPLETED
    }
}
