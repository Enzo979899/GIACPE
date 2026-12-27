package dev.enzo.giacpe.notification.application;

import java.time.Instant;
import java.util.UUID;

public record NotificationInboxEntry(UUID id, String eventType, String description, Instant occurredAt,
                                     String referenceType, UUID referenceId, Instant readAt, Target target) {

    public record Target(String type, UUID id, String scope) {}
}
