package dev.enzo.giacpe.alert.detection.ingestion.application;

import dev.enzo.giacpe.alert.detection.communication.application.port.IngestionCommunication;
import dev.enzo.giacpe.alert.evidence.application.EvidenceOrigin;
import dev.enzo.giacpe.alert.evidence.application.port.CaptureRecorder;
import dev.enzo.giacpe.alert.evidence.application.port.CaptureRecorder.Capture;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.detection.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestion;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestionNotifier;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionPriority;
import dev.enzo.giacpe.shared.application.ApplicationException;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent.Kind.*;
import static dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type.INITIAL_CAPTURE;
import static dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type.UPDATE_CAPTURE;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

public class DetectionIngestionService implements DetectionIngestion {

    private static final Instant MIN_DETECTED_AT = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_DETECTED_AT = Instant.parse("9999-12-31T23:59:59.999999Z");

    private final DetectionEventRepository events;
    private final DetectionCameraLookup cameras;

    private final AlertReviewRepository alerts;
    private final IngestionCommunication communication;
    private final DetectionIngestionNotifier notifier;
    private final Clock clock;
    private final CaptureRecorder evidence;
    private final boolean communicationMonitoringEnabled;

    public DetectionIngestionService(DetectionEventRepository events, DetectionCameraLookup cameras,
                                     AlertReviewRepository alerts, IngestionCommunication communication,
                                     DetectionIngestionNotifier notifier,
                                     Clock clock, CaptureRecorder evidence, boolean communicationMonitoringEnabled) {
        this.events = events;
        this.cameras = cameras;
        this.alerts = alerts;
        this.communication = communication;
        this.notifier = notifier;
        this.clock = clock;
        this.evidence = evidence;
        this.communicationMonitoringEnabled = communicationMonitoringEnabled;
    }

    @Override
    public Receipt ingest(DetectionEvent event, UUID authorizedCameraId, Capture capture) {
        validate(event);
        if (!event.cameraId().equals(authorizedCameraId)) {
            throw new ApplicationException(FORBIDDEN, "The producer is not authorized for this camera");
        }

        if (capture != null && event.kind() == FIN_SEGUIMIENTO) {
            throw new ApplicationException(INVALID_INPUT, "Captures are only allowed on INICIO or ACTUALIZACION");
        }

        var camera = cameras.lockById(event.cameraId());
        events.lockEventAndSituation(event.eventId(), event.situationId());
        var previous = events.findByEventId(event.eventId());
        if (previous.isPresent()) {
            AcceptedEvent accepted = previous.get();
            if (!accepted.matches(event)) {
                throw new ApplicationException(CONFLICT, "The event ID already belongs to a different event");
            }
            return new Receipt(accepted, true);
        }

        if (event.kind() == FIN_SEGUIMIENTO && "PERDIDA_DE_COMUNICACION".equalsIgnoreCase(event.endReason().strip())) {
            throw new ApplicationException(INVALID_INPUT, "Communication loss must be reported separately");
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

        Instant receivedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var connection = communicationMonitoringEnabled ? communication.findConnection(event.cameraId())
                : Optional.<IngestionCommunication.Connection>empty();
        if (connection.isPresent() && !connection.get().isLiveAt(receivedAt)) {
            throw new ApplicationException(CONFLICT, "Camera communication must be restored by heartbeat");
        }
        var interruption = communicationMonitoringEnabled ? communication.findInterruption(event.situationId())
                : Optional.<Instant>empty();
        if (event.recovered()) {
            if (latest.isEmpty() || interruption.isEmpty()
                    || event.detectedAt().isBefore(latest.get().event().detectedAt())
                    || !event.detectedAt().isBefore(interruption.get())
                    || event.detectedAt().isAfter(receivedAt)) {
                throw new ApplicationException(CONFLICT, "Recovery requires an existing interrupted situation and a valid pre-interruption timestamp");
            }
        } else if (interruption.isPresent() || (connection.isPresent() && connection.get().lastInterruptionAt() != null
                && event.detectedAt().isBefore(connection.get().lastInterruptionAt()))) {
            throw new ApplicationException(CONFLICT, "Use a new situation ID for detections after an interruption");
        }

        Receipt receipt = latest.isEmpty() ? start(event, receivedAt, camera
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Camera not found")), capture)
                : continueTracking(event, latest.get(), receivedAt, capture);
        if (communicationMonitoringEnabled && connection.isEmpty() && camera.filter(DetectionCameraLookup.Origin::active).isPresent()) {
            communication.startMonitoring(event.cameraId(), receivedAt);
        }
        return receipt;
    }

    private Receipt start(DetectionEvent event, Instant receivedAt, DetectionCameraLookup.Origin camera,
                          Capture capture) {
        if (!camera.active()) {
            throw new ApplicationException(FORBIDDEN, "The camera is inactive");
        }

        var priority = DetectionPriority.forType(event.detectionType());
        Alert alert = new Alert(UUID.randomUUID(), event.cameraId(), event.detectedAt(),
                event.detectionType(), priority, Alert.Status.PENDING, false, event.aiReport());
        AcceptedEvent accepted = new AcceptedEvent(event, alert.id(), receivedAt, priority, null,
                DetectionEvent.aiReportFingerprint(event.aiReport()));
        events.insertStart(accepted, alert, new Alert.HistoryEntry(receivedAt, "Detection tracking started"));
        if (evidence.record(evidenceOrigin(event), INITIAL_CAPTURE, capture)) {
            events.markEvidenceAvailable(alert.id());
            alert = new Alert(alert.id(), alert.cameraId(), alert.detectedAt(),
                    alert.detectionType(), priority, alert.status(), true, alert.aiReport());
        }
        notifier.alertCreated(alert, receivedAt);
        return new Receipt(accepted, false);
    }

    private Receipt continueTracking(DetectionEvent event, AcceptedEvent latest, Instant receivedAt, Capture capture) {
        if (!event.cameraId().equals(latest.event().cameraId())) {
            throw new ApplicationException(FORBIDDEN, "The camera must match the situation's origin");
        }

        if (event.kind() == FIN_SEGUIMIENTO) {
            var accepted = new AcceptedEvent(event, latest.alertId(), receivedAt, null, null, null);
            String description = event.recovered() ? "Recovered tracking end: " : "Detection tracking ended: ";
            events.append(accepted, new Alert.HistoryEntry(receivedAt, description + event.endReason()));
            return new Receipt(accepted, false);
        }

        Alert alert = alerts.lock(latest.alertId()).orElseThrow();
        var priority = DetectionPriority.forType(event.detectionType());
        String description = "Detection updated: " + event.detectionType();
        Alert.Priority previousMaxPriority = null;
        if (priority.compareTo(alert.maxPriority()) > 0) {
            previousMaxPriority = alert.maxPriority();
            var incident = events.raisePriority(alert.id(), priority);
            boolean historical = event.recovered() || alert.status() == Alert.Status.DISCARDED
                    || incident.filter(value -> !value.isActive()).isPresent();
            String increase = "maximum priority increased from " + alert.maxPriority() + " to " + priority;
            description += " (" + increase + ")";
            notifier.priorityIncreased(alert, incident, increase, historical, receivedAt);
        }

        var accepted = new AcceptedEvent(event, alert.id(), receivedAt, priority, previousMaxPriority, null);
        events.append(accepted, new Alert.HistoryEntry(receivedAt, description));
        if (capture != null && evidence.record(evidenceOrigin(event), UPDATE_CAPTURE, capture)) {
            events.markEvidenceAvailable(alert.id());
        }
        return new Receipt(accepted, false);
    }

    private EvidenceOrigin evidenceOrigin(DetectionEvent event) {
        return new EvidenceOrigin(event.eventId(), event.situationId(), event.cameraId(), event.detectedAt());
    }

    private void validate(DetectionEvent event) {
        if (event.eventId() == null || event.situationId() == null || event.kind() == null
                || event.sequence() < 1 || event.cameraId() == null
                || event.detectionType() == null || event.detectionType().isBlank()
                || event.detectionType().length() > 255 || event.detectionType().indexOf(0) >= 0
                || event.detectedAt() == null) {
            throw new ApplicationException(INVALID_INPUT, "Invalid or missing detection event fields");
        }
        if (event.aiReport() != null && (event.kind() != INICIO || event.aiReport().isBlank()
                || event.aiReport().length() > 20_000 || event.aiReport().indexOf(0) >= 0)) {
            throw new ApplicationException(INVALID_INPUT, "AI report is only allowed on INICIO and must be valid text");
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
}
