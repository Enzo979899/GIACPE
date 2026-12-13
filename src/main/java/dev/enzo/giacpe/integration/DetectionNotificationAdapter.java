package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunicationRepository.AffectedTracking;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunicationRepository.Outage;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestionNotifier;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionInterruptionNotifier;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.notification.application.NotificationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

@Component
class DetectionNotificationAdapter implements DetectionInterruptionNotifier, DetectionIngestionNotifier {

    private final ApplicationEventPublisher publisher;

    DetectionNotificationAdapter(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    @Override
    public void alertCreated(Alert alert, Instant occurredAt) {
        publisher.publishEvent(NotificationEvent.central(NotificationEvent.Type.ALERT_CREATED,
                "New alert: " + alert.detectionType() + " (" + alert.maxPriority() + ")", occurredAt,
                NotificationEvent.Reference.ALERT, alert.id()));
    }

    @Override
    public void priorityIncreased(Alert alert, Optional<Incident> incident, String increase, boolean historical,
                                  Instant occurredAt) {
        publisher.publishEvent(NotificationEvent.central(
                historical ? NotificationEvent.Type.HISTORICAL_PRIORITY_INCREASED
                        : NotificationEvent.Type.ACTIVE_PRIORITY_INCREASED,
                (historical ? "Historical update: " : "Active situation: ") + increase, occurredAt,
                incident.isPresent() ? NotificationEvent.Reference.INCIDENT : NotificationEvent.Reference.ALERT,
                incident.map(Incident::id).orElse(alert.id())));
    }

    @Override
    public void notify(Outage outage, AffectedTracking tracking) {
        publisher.publishEvent(NotificationEvent.central(NotificationEvent.Type.PERDIDA_DE_COMUNICACION,
                "Communication lost for camera " + outage.cameraId() + ", situation " + tracking.situationId()
                        + ". Tracking incomplete. Cause: " + (outage.cause() == null ? "unknown" : outage.cause()),
                outage.occurredAt(), NotificationEvent.Reference.ALERT, tracking.alertId()));
    }
}
