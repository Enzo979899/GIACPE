package dev.enzo.giacpe.notification.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NotificationEvent(Type type, String description, Instant occurredAt,
                                Reference reference, UUID referenceId, UUID recipientId) {

    public static NotificationEvent central(Type type, String description, Instant occurredAt,
                                            Reference reference, UUID referenceId) {
        return new NotificationEvent(type, description, occurredAt, reference, referenceId, null);
    }

    public static NotificationEvent individual(Type type, String description, Reference reference,
                                               UUID referenceId, UUID recipientId) {
        return new NotificationEvent(type, description, Instant.now(), reference, referenceId,
                Objects.requireNonNull(recipientId));
    }

    public enum Type {
        ALERT_CREATED, ACTIVE_PRIORITY_INCREASED, HISTORICAL_PRIORITY_INCREASED, PERDIDA_DE_COMUNICACION,
        INCIDENT_OFFICER_ASSIGNED, INCIDENT_OFFICER_REMOVED, INCIDENT_OFFICER_REASSIGNED,
        INCIDENT_OFFICER_DEACTIVATED, RESOLUTION_REQUEST_SUBMITTED, RESOLUTION_REQUEST_APPROVED,
        RESOLUTION_REQUEST_REJECTED, RESOLUTION_REQUEST_CANCELLED
    }

    public enum Reference {
        ALERT, INCIDENT, RESOLUTION_REQUEST
    }
}
