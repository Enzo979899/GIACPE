package dev.enzo.giacpe.alert.evidence.application;

import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestion.Capture;
import dev.enzo.giacpe.alert.evidence.application.port.CaptureRecorder;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceRepository;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Failure;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.UUID;

import static dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent.Kind.*;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
public class EvidenceWriteService implements CaptureRecorder {

    private final EvidenceRepository evidence;
    private final EvidenceMediaStore media;
    private final DetectionEventRepository events;
    private final AlertReviewRepository alerts;
    private final ActiveCentralOperatorLookup operators;

    public EvidenceWriteService(EvidenceRepository evidence, EvidenceMediaStore media,
                                DetectionEventRepository events, AlertReviewRepository alerts,
                                ActiveCentralOperatorLookup operators) {
        this.evidence = evidence;
        this.media = media;
        this.events = events;
        this.alerts = alerts;
        this.operators = operators;
    }

    @Override
    public boolean record(AcceptedEvent accepted, Type type, Capture capture) {
        UUID id = UUID.randomUUID();
        Failure failure = switch (capture) {
            case null -> Failure.NOT_PROVIDED;
            case Capture.Failed failed -> failed.reason();
            case Capture.Image image -> media.store(id, accepted.event().eventId(), image.bytes())
                    ? null : Failure.STORAGE_FAILED;
        };
        var image = failure == null ? (Capture.Image) capture : null;
        save(accepted, id, type, image == null ? null : image.mediaType(),
                image == null ? null : image.bytes().length, failure);
        return failure == null;
    }

    @Transactional
    public Delivery deliver(UUID cameraId, UUID eventId, Type type, String mediaType, byte[] bytes) {
        var accepted = events.findByEventId(eventId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Detection event not found"));
        var event = accepted.event();
        if (!event.cameraId().equals(cameraId)) {
            throw new ApplicationException(FORBIDDEN, "The producer is not authorized for this camera");
        }
        boolean compatible = switch (type) {
            case INITIAL_CAPTURE -> event.kind() == INICIO;
            case UPDATE_CAPTURE -> event.kind() == ACTUALIZACION;
            case SELECTED_CLIP -> event.kind() != FIN_SEGUIMIENTO;
        };
        if (!compatible) {
            throw new ApplicationException(INVALID_INPUT, "Evidence type does not match the original event");
        }

        lockAlert(accepted.alertId());
        var previous = evidence.findByEventAndType(eventId, type);
        if (previous.isPresent()) {
            var entry = previous.get();
            if (entry.suppressedAt() != null) {
                throw new ApplicationException(CONFLICT, "Evidence was suppressed");
            }
            if (entry.available()) {
                if (mediaType.equals(entry.mediaType())
                        && media.read(entry.id()).filter(stored -> Arrays.equals(stored, bytes)).isPresent()) {
                    return new Delivery(entry.id(), true);
                }
                throw new ApplicationException(CONFLICT, "Different evidence already exists for this event and type");
            }
        }

        UUID id = previous.map(DetectionEvidence::id).orElseGet(UUID::randomUUID);
        if (!media.store(id, eventId, bytes)) {
            throw new IllegalStateException("Unable to store delivered evidence");
        }
        save(accepted, id, type, mediaType, bytes.length, null);
        events.markEvidenceAvailable(accepted.alertId());
        return new Delivery(id, false);
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional
    public void suppress(UUID alertId, UUID evidenceId, String reason) {
        UUID actorId = operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active administrator required"));
        String justification = reason == null ? "" : reason.strip();
        if (justification.isEmpty() || justification.length() > 500 || justification.indexOf(0) >= 0) {
            throw new ApplicationException(INVALID_INPUT, "A suppression reason of up to 500 characters is required");
        }
        lockAlert(alertId);
        var entry = evidence.findByAlertAndId(alertId, evidenceId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Evidence not found"));
        if (entry.suppressedAt() != null) {
            return;
        }
        if (!entry.available()) {
            throw new ApplicationException(CONFLICT, "Evidence has no media to suppress");
        }
        evidence.suppress(alertId, entry, actorId, justification);
        media.delete(entry.id());
    }

    private void save(AcceptedEvent accepted, UUID id, Type type, String mediaType, Integer size, Failure failure) {
        var event = accepted.event();
        evidence.save(new DetectionEvidence(id, event.eventId(), event.situationId(), event.cameraId(),
                event.detectedAt(), type, mediaType, size, failure, null));
    }

    private void lockAlert(UUID id) {
        alerts.lock(id).orElseThrow(() -> new ApplicationException(NOT_FOUND, "Alert not found"));
    }

    public record Delivery(UUID evidenceId, boolean replay) {}
}
