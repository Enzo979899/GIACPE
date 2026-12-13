package dev.enzo.giacpe.alert.detection.communication.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DetectionCommunicationRepository {

    Optional<Connection> findConnection(UUID cameraId);

    void saveConnection(UUID cameraId, Connection connection);

    List<UUID> findExpired(Instant now);

    Optional<Outage> findOutage(UUID id);

    Optional<Instant> findInterruption(UUID situationId);

    List<AffectedTracking> recordInterruption(Outage outage);

    record Connection(Instant deadline, Instant lastInterruptionAt) {
        public boolean isLiveAt(Instant now) {
            return deadline != null && deadline.isAfter(now);
        }
    }

    record Outage(UUID id, UUID cameraId, Instant occurredAt, String cause) {}

    record AffectedTracking(UUID situationId, UUID alertId) {}
}
