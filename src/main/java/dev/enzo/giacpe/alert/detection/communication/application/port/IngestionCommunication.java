package dev.enzo.giacpe.alert.detection.communication.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface IngestionCommunication {

    Optional<Connection> findConnection(UUID cameraId);

    Optional<Instant> findInterruption(UUID situationId);

    void startMonitoring(UUID cameraId, Instant receivedAt);

    record Connection(Instant deadline, Instant lastInterruptionAt) {
        public boolean isLiveAt(Instant now) {
            return deadline != null && deadline.isAfter(now);
        }
    }
}
