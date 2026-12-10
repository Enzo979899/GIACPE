package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.alert.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.domain.model.DetectionEvent;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
public class DetectionIngestionService {

    private static final Instant MIN_DETECTED_AT = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_DETECTED_AT = Instant.parse("9999-12-31T23:59:59.999999Z");

    private final DetectionEventRepository events;
    private final DetectionCameraLookup cameras;

    public DetectionIngestionService(DetectionEventRepository events, DetectionCameraLookup cameras) {
        this.events = events;
        this.cameras = cameras;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt ingest(DetectionEvent event, UUID authorizedCameraId) {
        Instant receivedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        validate(event);
        if (!event.cameraId().equals(authorizedCameraId)) {
            throw new ApplicationException(FORBIDDEN, "The producer is not authorized for this camera");
        }

        events.lockEventAndSituation(event.eventId(), event.situationId());
        var previous = events.findByEventId(event.eventId());
        if (previous.isPresent()) {
            AcceptedEvent accepted = previous.get();
            if (!accepted.event().equals(event)) {
                throw new ApplicationException(CONFLICT, "The event ID already belongs to a different event");
            }
            return new Receipt(accepted, true);
        }

        long expectedSequence = events.lastSequence(event.situationId()) + 1;
        if (event.sequence() != expectedSequence) {
            throw new UnexpectedSequence(expectedSequence);
        }
        if (event.kind() != DetectionEvent.Kind.INICIO) {
            throw new UnsupportedEventKind();
        }
        if (expectedSequence != 1) {
            throw new ApplicationException(CONFLICT, "The situation has already started");
        }

        var camera = cameras.lockById(event.cameraId())
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Camera not found"));
        if (!camera.active()) {
            throw new ApplicationException(FORBIDDEN, "The camera is inactive");
        }
        if (!event.zoneId().equals(camera.zoneId())) {
            throw new ApplicationException(INVALID_INPUT, "The zone does not match the camera's active zone");
        }

        Alert alert = new Alert(UUID.randomUUID(), event.cameraId(), event.zoneId(), event.detectedAt(),
                event.detectionType(), event.priority(), Alert.Status.PENDING, false);
        AcceptedEvent accepted = new AcceptedEvent(event, alert.id(), receivedAt);
        events.insertStart(accepted, alert, new Alert.HistoryEntry(receivedAt, "Detection tracking started"));
        return new Receipt(accepted, false);
    }

    private void validate(DetectionEvent event) {
        if (event.eventId() == null || event.situationId() == null || event.kind() == null
                || event.sequence() < 1 || event.cameraId() == null || event.zoneId() == null
                || event.detectionType() == null || event.detectionType().isBlank()
                || event.detectionType().length() > 255 || event.detectionType().indexOf(0) >= 0
                || event.priority() == null || event.detectedAt() == null) {
            throw new ApplicationException(INVALID_INPUT, "Invalid or missing detection event fields");
        }
        Instant detectedAt = event.detectedAt();
        if (detectedAt.isBefore(MIN_DETECTED_AT) || detectedAt.isAfter(MAX_DETECTED_AT)
                || detectedAt.getNano() % 1_000 != 0) {
            throw new ApplicationException(INVALID_INPUT, "The detection timestamp must have microsecond precision or less");
        }
    }

    public record Receipt(AcceptedEvent accepted, boolean replay) {}

    public static class UnexpectedSequence extends RuntimeException {
        private final long expectedSequence;

        public UnexpectedSequence(long expectedSequence) {
            this.expectedSequence = expectedSequence;
        }

        public long expectedSequence() {
            return expectedSequence;
        }
    }

    public static class UnsupportedEventKind extends RuntimeException {}
}
