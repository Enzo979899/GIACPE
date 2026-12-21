package dev.enzo.giacpe.alert.detection.ingestion.application.port;

import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface DetectionEventRepository {

    void lockEventAndSituation(UUID eventId, UUID situationId);

    Optional<AcceptedEvent> findByEventId(UUID eventId);

    Optional<AcceptedEvent> findLatest(UUID situationId);

    void insertStart(AcceptedEvent event, Alert alert, Alert.HistoryEntry history);

    void markEvidenceAvailable(UUID alertId);

    void append(AcceptedEvent event, Alert.HistoryEntry history);

    Optional<Incident> raisePriority(UUID alertId, Alert.Priority priority);

    record AcceptedEvent(DetectionEvent event, UUID alertId, Instant receivedAt,
                         Alert.Priority officialPriority, Alert.Priority previousMaxPriority,
                         String aiReportFingerprint) {

        public boolean matches(DetectionEvent candidate) {
            return event.equals(candidate)
                    || (event.samePayloadExceptAiReport(candidate)
                    && aiReportFingerprint != null
                    && aiReportFingerprint.equals(DetectionEvent.aiReportFingerprint(candidate.aiReport())));
        }
    }
}
