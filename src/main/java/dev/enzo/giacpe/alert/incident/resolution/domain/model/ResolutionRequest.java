package dev.enzo.giacpe.alert.incident.resolution.domain.model;

import java.time.Instant;
import java.util.UUID;

public record ResolutionRequest(UUID id, UUID incidentId, UUID authorId, String description,
                                String reason, Instant submittedAt, Status status) {

    public static ResolutionRequest submit(UUID incidentId, UUID authorId, String description,
                                           String reason, Instant submittedAt) {
        return new ResolutionRequest(UUID.randomUUID(), incidentId, authorId, description.strip(),
                reason.strip(), submittedAt, Status.PENDING);
    }

    public ResolutionRequest transitionTo(Status next) {
        if (status != Status.PENDING || next == null || next == Status.PENDING) {
            throw new IllegalStateException("Only a pending resolution request can transition to a terminal state");
        }
        return new ResolutionRequest(id, incidentId, authorId, description, reason, submittedAt, next);
    }

    public enum Status {
        PENDING, APPROVED, REJECTED, CANCELLED
    }
}
