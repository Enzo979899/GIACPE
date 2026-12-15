package dev.enzo.giacpe.alert.casehistory.application;

import dev.enzo.giacpe.alert.incident.application.port.AuthorizedIncidentAlertLookup;
import dev.enzo.giacpe.alert.access.port.ActiveGlobalAdministratorLookup;
import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.access.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.casehistory.application.port.CaseArchiveRepository;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class CaseArchiveService {

    private final ActiveGlobalAdministratorLookup administrators;
    private final ActiveCentralOperatorLookup operators;
    private final FieldOfficerLookup officers;
    private final AlertReviewRepository alerts;
    private final AuthorizedIncidentAlertLookup incidents;
    private final CaseArchiveRepository archives;

    public CaseArchiveService(ActiveGlobalAdministratorLookup administrators, ActiveCentralOperatorLookup operators,
                              FieldOfficerLookup officers, AlertReviewRepository alerts,
                              AuthorizedIncidentAlertLookup incidents, CaseArchiveRepository archives) {
        this.administrators = administrators;
        this.operators = operators;
        this.officers = officers;
        this.alerts = alerts;
        this.incidents = incidents;
        this.archives = archives;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER', 'FIELD_OFFICER')")
    @Transactional(readOnly = true)
    public List<ArchiveCase> listArchived(ArchiveCaseFilter filter) {
        if (operators.currentId().isPresent()) {
            return archives.list(true, Optional.empty(), filter);
        }
        UUID officerId = officers.currentActiveId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active case viewer required"));
        return archives.list(true, Optional.of(officerId), filter);
    }

    @Transactional(readOnly = true)
    public List<ArchiveCase> listCandidates(ArchiveCaseFilter filter) {
        administratorId();
        return archives.list(false, Optional.empty(), filter);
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
