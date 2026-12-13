package dev.enzo.giacpe.alert.review.application;

import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
@PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
public class AlertReviewService {

    private final AlertReviewRepository alerts;
    private final ActiveCentralOperatorLookup reviewers;

    public AlertReviewService(AlertReviewRepository alerts, ActiveCentralOperatorLookup reviewers) {
        this.alerts = alerts;
        this.reviewers = reviewers;
    }

    @Transactional(readOnly = true)
    public List<Alert> pending() {
        reviewerId();
        return alerts.findPending();
    }

    @Transactional(readOnly = true)
    public List<Alert> archived() {
        reviewerId();
        return alerts.findArchived();
    }

    @Transactional(readOnly = true)
    public AlertDetail detail(UUID id) {
        reviewerId();
        Alert alert = alerts.find(id).orElseThrow(AlertReviewService::notFound);
        return new AlertDetail(alert, alerts.history(id));
    }

    @Transactional
    public Incident confirm(UUID id, String justification) {
        UUID reviewerId = reviewerId();
        Alert alert = decide(id, Alert.Status.CONFIRMED, reviewerId, justification);
        Incident incident = new Incident(UUID.randomUUID(), alert.id(), alert.cameraId(), alert.zoneId(),
                alert.maxPriority(), Incident.Status.OPEN, null);
        alerts.openIncident(incident, reviewerId);
        return incident;
    }

    @Transactional
    public void discard(UUID id, String justification) {
        decide(id, Alert.Status.DISCARDED, reviewerId(), justification);
    }

    private Alert decide(UUID id, Alert.Status status, UUID reviewerId, String justification) {
        Alert alert = alerts.lock(id).orElseThrow(AlertReviewService::notFound);
        if (alert.status() != Alert.Status.PENDING) {
            throw new ApplicationException(CONFLICT, "Alert status is " + alert.status());
        }
        String reason = justification == null ? null : justification.strip();
        if (!alert.evidenceAvailable() && (reason == null || reason.isEmpty())) {
            throw new ApplicationException(INVALID_INPUT, "Justification is required when no evidence is available");
        }
        alerts.recordDecision(id, status, reviewerId, alert.evidenceAvailable(), reason);
        return alert;
    }

    private UUID reviewerId() {
        return reviewers.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active alert reviewer required"));
    }

    private static ApplicationException notFound() {
        return new ApplicationException(NOT_FOUND, "Alert not found");
    }

    public record AlertDetail(Alert alert, List<Alert.HistoryEntry> history) {}
}
