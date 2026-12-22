package dev.enzo.giacpe.alert.incident.report.application;

import dev.enzo.giacpe.alert.incident.application.IncidentQueryService;
import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.incident.application.port.IncidentLock;
import dev.enzo.giacpe.alert.incident.report.application.port.IncidentReportRepository;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
public class IncidentReportService {

    private final IncidentQueryService incidents;
    private final IncidentLock incidentLock;
    private final ActiveCentralOperatorLookup operators;
    private final IncidentReportRepository reports;

    public IncidentReportService(IncidentQueryService incidents, IncidentLock incidentLock,
                                 ActiveCentralOperatorLookup operators, IncidentReportRepository reports) {
        this.incidents = incidents;
        this.incidentLock = incidentLock;
        this.operators = operators;
        this.reports = reports;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Document detail(UUID id) {
        var view = incidents.detail(id);
        Incident incident = view.incident();
        requireResolved(incident);
        return new Document(id, incident.alertId(), view.aiReport(), reports.find(id).orElse(null));
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional
    public Document complete(UUID id, String content) {
        UUID author = operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active central operator required"));
        if (content == null || content.isBlank() || content.indexOf(0) >= 0) {
            throw new ApplicationException(INVALID_INPUT, "Report content is required");
        }
        Incident incident = incidentLock.lock(id)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
        requireResolved(incident);

        var existing = reports.find(id);
        if (existing.isPresent()) {
            IncidentReport report = existing.get();
            if (report.authorId().equals(author) && report.content().equals(content.strip())) {
                return new Document(id, incident.alertId(), incidents.detail(id).aiReport(), report);
            }
            throw new ApplicationException(CONFLICT, "The human report is already completed");
        }
        return new Document(id, incident.alertId(), incidents.detail(id).aiReport(), reports.complete(id, author, content.strip()));
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional
    public Document deleteHuman(UUID id) {
        UUID actor = operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active global administrator required"));
        requireIncident(id);
        reports.deleteHuman(id, actor);
        return detail(id);
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional
    public Document deleteAutomatic(UUID id) {
        UUID actor = operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active global administrator required"));
        requireIncident(id);
        reports.deleteAutomatic(id, actor);
        return document(id);
    }

    private static void requireResolved(Incident incident) {
        if (incident.status() != Incident.Status.RESOLVED) {
            throw new ApplicationException(CONFLICT, "The incident must be resolved");
        }
    }

    private void requireIncident(UUID id) {
        incidents.detail(id);
    }

    private Document document(UUID id) {
        var view = incidents.detail(id);
        return new Document(id, view.incident().alertId(), view.aiReport(), reports.find(id).orElse(null));
    }

    public record Document(UUID incidentId, UUID alertId, String aiReport, IncidentReport report) {

        public IncidentReport.Status status() {
            return report == null ? IncidentReport.Status.PENDING : IncidentReport.Status.COMPLETED;
        }
    }
}
