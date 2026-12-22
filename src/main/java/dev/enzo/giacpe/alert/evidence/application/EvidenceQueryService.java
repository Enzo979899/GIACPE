package dev.enzo.giacpe.alert.evidence.application;

import dev.enzo.giacpe.alert.review.application.AlertReviewService;
import dev.enzo.giacpe.alert.incident.application.port.AuthorizedIncidentAlertLookup;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceRepository;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.NOT_FOUND;

@Service
@Transactional(readOnly = true)
public class EvidenceQueryService {

    private final AlertReviewService alerts;
    private final AuthorizedIncidentAlertLookup incidents;
    private final EvidenceRepository evidence;
    private final EvidenceMediaStore media;

    public EvidenceQueryService(AlertReviewService alerts, AuthorizedIncidentAlertLookup incidents,
                                EvidenceRepository evidence, EvidenceMediaStore media) {
        this.alerts = alerts;
        this.incidents = incidents;
        this.evidence = evidence;
        this.media = media;
    }

    public List<DetectionEvidence> forAlert(UUID alertId) {
        alerts.detail(alertId);
        return evidence.findByAlert(alertId);
    }

    public Content alertContent(UUID alertId, UUID evidenceId) {
        alerts.detail(alertId);
        return content(alertId, evidenceId);
    }

    public List<DetectionEvidence> forIncident(UUID incidentId) {
        return evidence.findByAlert(incidents.alertIdForIncident(incidentId));
    }

    public Content incidentContent(UUID incidentId, UUID evidenceId) {
        return content(incidents.alertIdForIncident(incidentId), evidenceId);
    }

    private Content content(UUID alertId, UUID evidenceId) {
        var entry = evidence.findByAlertAndId(alertId, evidenceId)
                .filter(DetectionEvidence::available)
                .orElseThrow(EvidenceQueryService::notFound);
        return new Content(entry.mediaType(), media.read(entry.id(), entry.storageKey())
                .orElseThrow(EvidenceQueryService::notFound));
    }

    private static ApplicationException notFound() {
        return new ApplicationException(NOT_FOUND, "Evidence content not found");
    }

    public record Content(String mediaType, byte[] bytes) {}
}
