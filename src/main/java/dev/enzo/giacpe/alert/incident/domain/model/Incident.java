package dev.enzo.giacpe.alert.incident.domain.model;

import dev.enzo.giacpe.alert.domain.model.Alert;
import java.util.UUID;

public record Incident(UUID id, UUID alertId, UUID cameraId, UUID zoneId, Alert.Priority maxPriority,
                       Status status, UUID responsibleOfficerId) {

    public boolean canActivateIntervention() {
        return status == Status.OPEN;
    }

    public boolean canAssignOfficer() {
        return responsibleOfficerId == null && isActive();
    }

    public boolean isActive() {
        return status == Status.OPEN || status == Status.IN_PROGRESS;
    }

    public enum Status {
        OPEN, IN_PROGRESS, RESOLVED
    }
}
