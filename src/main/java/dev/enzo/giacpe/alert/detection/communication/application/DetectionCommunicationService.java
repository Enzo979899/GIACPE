package dev.enzo.giacpe.alert.detection.communication.application;

import dev.enzo.giacpe.alert.detection.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunication;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunicationRepository;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunicationRepository.Outage;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionInterruptionNotifier;
import dev.enzo.giacpe.alert.detection.communication.application.port.IngestionCommunication;
import dev.enzo.giacpe.alert.detection.communication.application.port.IngestionCommunication.Connection;
import dev.enzo.giacpe.shared.application.ApplicationException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

public class DetectionCommunicationService implements DetectionCommunication, IngestionCommunication {

    private final DetectionCommunicationRepository repository;
    private final DetectionCameraLookup cameras;
    private final DetectionInterruptionNotifier notifier;
    private final Clock clock;
    private final Duration timeout;

    public DetectionCommunicationService(DetectionCommunicationRepository repository, DetectionCameraLookup cameras,
                                         DetectionInterruptionNotifier notifier,
                                         Clock clock, Duration timeout) {
        if (timeout.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("Detection communication timeout must be at least one second");
        }
        this.repository = repository;
        this.cameras = cameras;
        this.notifier = notifier;
        this.clock = clock;
        this.timeout = timeout;
    }

    @Override
    public void heartbeat(UUID cameraId) {
        requireActiveCamera(cameraId);
        Instant now = now();
        var connection = repository.findConnection(cameraId).orElse(new Connection(null, null));
        connection = expireIfDue(cameraId, connection, now);
        repository.saveConnection(cameraId, new Connection(now.plus(timeout), connection.lastInterruptionAt()));
    }

    @Override
    public void reportFailure(UUID cameraId, UUID failureId, String cause) {
        if (failureId == null || (cause != null && (cause.isBlank() || cause.length() > 255 || cause.indexOf(0) >= 0))) {
            throw new ApplicationException(INVALID_INPUT, "A failure ID and a valid optional cause are required");
        }
        requireActiveCamera(cameraId);
        var existing = repository.findOutage(failureId);
        if (existing.isPresent()) {
            if (!cameraId.equals(existing.get().cameraId()) || !Objects.equals(cause, existing.get().cause())) {
                throw new ApplicationException(CONFLICT, "The failure ID already belongs to a different outage");
            }
            return;
        }

        Instant now = now();
        var connection = repository.findConnection(cameraId).orElse(new Connection(null, null));
        if (connection.deadline() == null && connection.lastInterruptionAt() != null) {
            throw new ApplicationException(CONFLICT, "The camera communication is already interrupted");
        }
        Instant cutoff = connection.deadline() != null && !connection.isLiveAt(now) ? connection.deadline() : now;
        interrupt(new Outage(failureId, cameraId, cutoff, cause));
    }

    @Override
    public Optional<Connection> findConnection(UUID cameraId) {
        return repository.findConnection(cameraId);
    }

    @Override
    public Optional<Instant> findInterruption(UUID situationId) {
        return repository.findInterruption(situationId);
    }

    @Override
    public void startMonitoring(UUID cameraId, Instant receivedAt) {
        repository.saveConnection(cameraId, new Connection(receivedAt.plus(timeout), null));
    }

    @Override
    public List<UUID> expiredCameras() {
        return repository.findExpired(now());
    }

    @Override
    public void expire(UUID cameraId) {
        if (cameras.lockById(cameraId).isPresent()) {
            repository.findConnection(cameraId).ifPresent(connection -> expireIfDue(cameraId, connection, now()));
        }
    }

    private Connection expireIfDue(UUID cameraId, Connection connection, Instant now) {
        if (connection.deadline() != null && !connection.isLiveAt(now)) {
            return interrupt(new Outage(UUID.randomUUID(), cameraId, connection.deadline(), null));
        }
        return connection;
    }

    private Connection interrupt(Outage outage) {
        var connection = new Connection(null, outage.occurredAt());
        repository.recordInterruption(outage).forEach(tracking -> notifier.notify(outage, tracking));
        repository.saveConnection(outage.cameraId(), connection);
        return connection;
    }

    private void requireActiveCamera(UUID cameraId) {
        var camera = cameras.lockById(cameraId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Camera not found"));
        if (!camera.active()) {
            throw new ApplicationException(FORBIDDEN, "The camera is inactive");
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
