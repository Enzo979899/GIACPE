package dev.enzo.giacpe.notification.infrastructure.web;

import dev.enzo.giacpe.notification.application.NotificationInboxEntry;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(UUID id, String eventType, String description, Instant occurredAt,
                                   String referenceType, UUID referenceId, String readStatus, Instant readAt) {

    static NotificationResponse from(NotificationInboxEntry entry) {
        return new NotificationResponse(entry.id(), entry.eventType(), entry.description(), entry.occurredAt(),
                entry.referenceType(), entry.referenceId(), entry.readAt() == null ? "PENDING" : "READ",
                entry.readAt());
    }
}
