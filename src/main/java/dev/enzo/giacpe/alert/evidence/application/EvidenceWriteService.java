package dev.enzo.giacpe.alert.evidence.application;

import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.evidence.application.port.CaptureRecorder;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceEventAccess;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceEventAccess.Kind;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceRepository;
import dev.enzo.giacpe.alert.incident.application.port.AuthorizedIncidentAlertLookup;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Failure;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
public class EvidenceWriteService implements CaptureRecorder {

    private final EvidenceRepository evidence;
    private final EvidenceMediaStore media;
    private final EvidenceEventAccess events;
    private final AlertReviewRepository alerts;
    private final ActiveCentralOperatorLookup operators;
    private final AuthorizedIncidentAlertLookup incidents;

    public EvidenceWriteService(EvidenceRepository evidence, EvidenceMediaStore media,
                                EvidenceEventAccess events, AlertReviewRepository alerts,
                                ActiveCentralOperatorLookup operators,
                                AuthorizedIncidentAlertLookup incidents) {
        this.evidence = evidence;
        this.media = media;
        this.events = events;
        this.alerts = alerts;
        this.operators = operators;
        this.incidents = incidents;
    }

    @Override
    public boolean record(EvidenceOrigin origin, Type type, Capture capture) {
        UUID id = UUID.randomUUID();
        if (capture instanceof Capture.Image image) {
            var key = media.store(id, origin.eventId(), image.mediaType(), image.bytes());
            if (key.isPresent()) {
                save(origin, id, type, image.mediaType(), image.bytes().length, null, key.get());
                return true;
            }
        }
        Failure failure = switch (capture) {
            case null -> Failure.NOT_PROVIDED;
            case Capture.Failed failed -> failed.reason();
            case Capture.Image ignored -> Failure.STORAGE_FAILED;
        };
        save(origin, id, type, null, null, failure, null);
        return false;
    }

    @Transactional
    public Delivery deliver(UUID cameraId, UUID eventId, Type type, String mediaType, byte[] bytes) {
        var event = events.findByEventId(eventId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Detection event not found"));
        if (!event.origin().cameraId().equals(cameraId)) {
            throw new ApplicationException(FORBIDDEN, "The producer is not authorized for this camera");
        }
        boolean compatible = switch (type) {
            case INITIAL_CAPTURE -> event.kind() == Kind.START;
            case UPDATE_CAPTURE -> event.kind() == Kind.UPDATE;
            case SELECTED_CLIP -> event.kind() != Kind.END;
        };
        if (!compatible) {
            throw new ApplicationException(INVALID_INPUT, "Evidence type does not match the original event");
        }

        lockAlert(event.alertId());
        var previous = evidence.findByEventAndType(eventId, type);
        if (previous.isPresent()) {
            var entry = previous.get();
            if (entry.suppressedAt() != null) {
                throw new ApplicationException(CONFLICT, "Evidence was suppressed");
            }
            if (entry.available()) {
                if (mediaType.equals(entry.mediaType())
                        && media.read(entry.id(), entry.storageKey()).filter(stored -> Arrays.equals(stored, bytes)).isPresent()) {
                    return new Delivery(entry.id(), true);
                }
                throw new ApplicationException(CONFLICT, "Different evidence already exists for this event and type");
            }
        }

        UUID id = previous.map(DetectionEvidence::id).orElseGet(UUID::randomUUID);
        String key = media.store(id, eventId, mediaType, bytes)
                .orElseThrow(() -> new IllegalStateException("Unable to store delivered evidence"));
        save(event.origin(), id, type, mediaType, bytes.length, null, key);
        events.markEvidenceAvailable(event.alertId());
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
        media.delete(entry.id(), entry.storageKey());
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional
    public void deleteForIncident(UUID incidentId, UUID evidenceId) {
        suppress(incidents.alertIdForIncident(incidentId), evidenceId,
                "Evidence deleted by global administrator");
    }

    private void save(EvidenceOrigin origin, UUID id, Type type, String mediaType, Integer size, Failure failure,
                      String storageKey) {
        evidence.save(new DetectionEvidence(id, origin.eventId(), origin.situationId(), origin.cameraId(),
                origin.detectedAt(), type, mediaType, size, failure, null, storageKey));
    }

    private void lockAlert(UUID id) {
        alerts.lock(id).orElseThrow(() -> new ApplicationException(NOT_FOUND, "Alert not found"));
    }

    public record Delivery(UUID evidenceId, boolean replay) {}
}
