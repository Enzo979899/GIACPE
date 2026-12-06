package dev.enzo.giacpe.alert.domain.model;

import java.util.UUID;

public record Incident(UUID id, UUID alertId, UUID cameraId, UUID zoneId, Alert.Priority maxPriority,
                       Status status) {

    public boolean canActivateIntervention() {
        return status == Status.OPEN;
    }

    public enum Status {
        OPEN, IN_PROGRESS, RESOLVED
    }
}
