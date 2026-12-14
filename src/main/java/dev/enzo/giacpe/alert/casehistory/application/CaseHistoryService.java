package dev.enzo.giacpe.alert.casehistory.application;

import dev.enzo.giacpe.alert.incident.application.port.AuthorizedIncidentAlertLookup;
import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.casehistory.application.port.CaseHistoryQuery;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.FORBIDDEN;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.NOT_FOUND;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class CaseHistoryService {

    private final AlertReviewRepository alerts;
    private final ActiveCentralOperatorLookup operators;
    private final AuthorizedIncidentAlertLookup incidents;
    private final CaseHistoryQuery history;

    public CaseHistoryService(AlertReviewRepository alerts, ActiveCentralOperatorLookup operators,
                              AuthorizedIncidentAlertLookup incidents, CaseHistoryQuery history) {
        this.alerts = alerts;
        this.operators = operators;
        this.incidents = incidents;
        this.history = history;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    public CaseHistory forAlert(UUID alertId) {
        operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active alert reviewer required"));
        alerts.find(alertId).orElseThrow(() -> new ApplicationException(NOT_FOUND, "Alert not found"));
        return history.findByAlert(alertId);
    }

    public CaseHistory forIncident(UUID incidentId) {
        return history.findByAlert(incidents.alertIdForIncident(incidentId));
    }
}
