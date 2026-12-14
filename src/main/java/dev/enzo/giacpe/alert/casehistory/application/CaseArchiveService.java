package dev.enzo.giacpe.alert.casehistory.application;

import dev.enzo.giacpe.alert.incident.application.port.AuthorizedIncidentAlertLookup;
import dev.enzo.giacpe.alert.access.port.ActiveGlobalAdministratorLookup;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.casehistory.application.port.CaseArchiveRepository;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class CaseArchiveService {

    private final ActiveGlobalAdministratorLookup administrators;
    private final AlertReviewRepository alerts;
    private final AuthorizedIncidentAlertLookup incidents;
    private final CaseArchiveRepository archives;

    public CaseArchiveService(ActiveGlobalAdministratorLookup administrators, AlertReviewRepository alerts,
                              AuthorizedIncidentAlertLookup incidents, CaseArchiveRepository archives) {
        this.administrators = administrators;
        this.alerts = alerts;
        this.incidents = incidents;
        this.archives = archives;
    }

    public void archiveAlert(UUID alertId) {
        archive(alertId, administratorId());
    }

    public void archiveIncident(UUID incidentId) {
        UUID actorId = administratorId();
        archive(incidents.alertIdForIncident(incidentId), actorId);
    }

    private UUID administratorId() {
        return administrators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active global administrator required"));
    }

    private void archive(UUID alertId, UUID actorId) {
        Alert alert = alerts.lock(alertId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Alert not found"));
        if (alert.status() == Alert.Status.PENDING ||
                (alert.status() == Alert.Status.CONFIRMED && !archives.hasResolvedIncident(alertId))) {
            throw new ApplicationException(CONFLICT, "The case must be discarded or resolved before archiving");
        }
        archives.recordArchive(alertId, actorId);
    }
}
