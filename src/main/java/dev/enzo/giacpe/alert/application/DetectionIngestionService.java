package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.alert.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.domain.model.DetectionEvent;
import dev.enzo.giacpe.alert.domain.model.DetectionPriority;
import dev.enzo.giacpe.notification.application.NotificationEvent;
import dev.enzo.giacpe.notification.application.NotificationEvent.Reference;
import dev.enzo.giacpe.notification.application.NotificationEvent.Type;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static dev.enzo.giacpe.alert.domain.model.DetectionEvent.Kind.*;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
public class DetectionIngestionService {

    private static final Instant MIN_DETECTED_AT = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_DETECTED_AT = Instant.parse("9999-12-31T23:59:59.999999Z");

    private final DetectionEventRepository events;
    private final DetectionCameraLookup cameras;

    private final AlertReviewRepository alerts;
    private final ApplicationEventPublisher publisher;

    public DetectionIngestionService(DetectionEventRepository events, DetectionCameraLookup cameras,
                                     AlertReviewRepository alerts, ApplicationEventPublisher publisher) {
        this.events = events;
        this.cameras = cameras;
        this.alerts = alerts;
        this.publisher = publisher;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt ingest(DetectionEvent event, UUID authorizedCameraId) {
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

        var latest = events.findLatest(event.situationId());
        if (latest.isPresent() && latest.get().event().kind() == FIN_SEGUIMIENTO) {
            throw new ApplicationException(CONFLICT, "Detection tracking has already ended");
        }
        long expectedSequence = latest.map(accepted -> accepted.event().sequence() + 1).orElse(1L);
        if (event.sequence() != expectedSequence) {
            throw new UnexpectedSequence(expectedSequence);
        }
        if ((event.kind() == INICIO) != latest.isEmpty()) {
            throw new ApplicationException(CONFLICT, "INICIO must be the first event of a situation");
        }

        Instant receivedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return latest.isEmpty() ? start(event, receivedAt) : continueTracking(event, latest.get(), receivedAt);
    }

    private Receipt start(DetectionEvent event, Instant receivedAt) {
        var camera = cameras.lockById(event.cameraId())
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Camera not found"));
        if (!camera.active()) {
            throw new ApplicationException(FORBIDDEN, "The camera is inactive");
        }
        if (!event.zoneId().equals(camera.zoneId())) {
            throw new ApplicationException(INVALID_INPUT, "The zone does not match the camera's active zone");
        }

        var priority = DetectionPriority.forType(event.detectionType());
        Alert alert = new Alert(UUID.randomUUID(), event.cameraId(), event.zoneId(), event.detectedAt(),
                event.detectionType(), priority, Alert.Status.PENDING, false);
        AcceptedEvent accepted = new AcceptedEvent(event, alert.id(), receivedAt, priority, null);
        events.insertStart(accepted, alert, new Alert.HistoryEntry(receivedAt, "Detection tracking started"));
        publisher.publishEvent(NotificationEvent.central(Type.ALERT_CREATED,
                "New alert: " + event.detectionType() + " (" + priority + ")", receivedAt, Reference.ALERT, alert.id()));
        return new Receipt(accepted, false);
    }

    private Receipt continueTracking(DetectionEvent event, AcceptedEvent latest, Instant receivedAt) {
        if (!event.cameraId().equals(latest.event().cameraId()) || !event.zoneId().equals(latest.event().zoneId())) {
            throw new ApplicationException(FORBIDDEN, "The camera and zone must match the situation's origin");
        }

        if (event.kind() == FIN_SEGUIMIENTO) {
            var accepted = new AcceptedEvent(event, latest.alertId(), receivedAt, null, null);
            events.append(accepted, new Alert.HistoryEntry(receivedAt, "Detection tracking ended: " + event.endReason()));
            return new Receipt(accepted, false);
        }

        Alert alert = alerts.lock(latest.alertId()).orElseThrow();
        var priority = DetectionPriority.forType(event.detectionType());
        String description = "Detection updated: " + event.detectionType();
        Alert.Priority previousMaxPriority = null;
        if (priority.compareTo(alert.maxPriority()) > 0) {
            previousMaxPriority = alert.maxPriority();
            var incident = events.raisePriority(alert.id(), priority);
            boolean historical = alert.status() == Alert.Status.DISCARDED
                    || incident.filter(value -> !value.isActive()).isPresent();
            String increase = "maximum priority increased from " + alert.maxPriority() + " to " + priority;
            description += " (" + increase + ")";
            publisher.publishEvent(NotificationEvent.central(
                    historical ? Type.HISTORICAL_PRIORITY_INCREASED : Type.ACTIVE_PRIORITY_INCREASED,
                    (historical ? "Historical update: " : "Active situation: ") + increase, receivedAt,
                    incident.isPresent() ? Reference.INCIDENT : Reference.ALERT,
                    incident.isPresent() ? incident.get().id() : alert.id()));
        }

        var accepted = new AcceptedEvent(event, alert.id(), receivedAt, priority, previousMaxPriority);
        events.append(accepted, new Alert.HistoryEntry(receivedAt, description));
        return new Receipt(accepted, false);
    }

    private void validate(DetectionEvent event) {
        if (event.eventId() == null || event.situationId() == null || event.kind() == null
                || event.sequence() < 1 || event.cameraId() == null || event.zoneId() == null
                || event.detectionType() == null || event.detectionType().isBlank()
                || event.detectionType().length() > 255 || event.detectionType().indexOf(0) >= 0
                || event.detectedAt() == null) {
            throw new ApplicationException(INVALID_INPUT, "Invalid or missing detection event fields");
        }
        String endReason = event.endReason();
        if (event.kind() == FIN_SEGUIMIENTO) {
            if (endReason == null || endReason.isBlank() || endReason.length() > 255 || endReason.indexOf(0) >= 0) {
                throw new ApplicationException(INVALID_INPUT, "A valid end reason is required to end tracking");
            }
        } else if (endReason != null) {
            throw new ApplicationException(INVALID_INPUT, "An end reason is only allowed when ending tracking");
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
}
