package dev.enzo.giacpe.alert.casehistory.infrastructure.web;

import dev.enzo.giacpe.alert.casehistory.application.CaseHistory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CaseHistoryResponse(UUID alertId, UUID incidentId, UUID cameraId, UUID zoneId,
                                  String maxPriority, Instant archivedAt, List<Entry> entries) {

    static CaseHistoryResponse from(CaseHistory history) {
        return new CaseHistoryResponse(history.alertId(), history.incidentId(), history.cameraId(),
                history.zoneId(), history.maxPriority().name(), history.archivedAt(),
                history.entries().stream().map(Entry::from).toList());
    }

    public record Entry(String source, String type, Instant occurredAt, UUID actorId, UUID eventId,
                        Instant detectedAt, Instant receivedAt, Boolean recovered, Map<String, Object> details) {

        private static Entry from(CaseHistory.Entry entry) {
            return new Entry(entry.source().name(), entry.type(), entry.occurredAt(), entry.actorId(),
                    entry.eventId(), entry.detectedAt(), entry.receivedAt(), entry.recovered(), entry.details());
        }
    }
}
