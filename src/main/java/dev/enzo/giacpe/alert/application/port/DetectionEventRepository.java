package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.domain.model.DetectionEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface DetectionEventRepository {

    void lockEventAndSituation(UUID eventId, UUID situationId);

    Optional<AcceptedEvent> findByEventId(UUID eventId);

    long lastSequence(UUID situationId);

    void insertStart(AcceptedEvent event, Alert alert, Alert.HistoryEntry history);

    record AcceptedEvent(DetectionEvent event, UUID alertId, Instant receivedAt) {}
}
