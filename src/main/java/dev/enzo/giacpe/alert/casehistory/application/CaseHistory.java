package dev.enzo.giacpe.alert.casehistory.application;

import dev.enzo.giacpe.alert.domain.model.Alert;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CaseHistory(UUID alertId, UUID incidentId, UUID cameraId, UUID zoneId,
                          Alert.Priority maxPriority, Instant archivedAt, List<Entry> entries) {

    public enum Source {
        DETECTION, ALERT_HISTORY, AUDIT, DETECTION_COMMUNICATION
    }

    public record Entry(Source source, String type, Instant occurredAt, UUID actorId, UUID eventId,
                        Instant detectedAt, Instant receivedAt, Boolean recovered, Map<String, Object> details) {}
}
