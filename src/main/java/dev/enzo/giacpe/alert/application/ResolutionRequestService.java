package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.application.port.ActiveGlobalAdministratorLookup;
import dev.enzo.giacpe.alert.application.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.application.port.IncidentLock;
import dev.enzo.giacpe.alert.application.port.ResolutionRequestRepository;
import dev.enzo.giacpe.alert.domain.model.Incident;
import dev.enzo.giacpe.alert.domain.model.ResolutionRequest;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
@PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'FIELD_OFFICER')")
public class ResolutionRequestService {

    private final IncidentLock incidents;
    private final ResolutionRequestRepository requests;
    private final ActiveGlobalAdministratorLookup administrators;
    private final FieldOfficerLookup officers;
    private final ActiveCentralOperatorLookup operators;

    public ResolutionRequestService(IncidentLock incidents, ResolutionRequestRepository requests,
                                    ActiveGlobalAdministratorLookup administrators, FieldOfficerLookup officers,
                                    ActiveCentralOperatorLookup operators) {
        this.incidents = incidents;
        this.requests = requests;
        this.administrators = administrators;
        this.officers = officers;
        this.operators = operators;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResolutionRequest submit(UUID incidentId, String description, String reason) {
        if (description == null || description.isBlank() || reason == null || reason.isBlank()) {
            throw new ApplicationException(INVALID_INPUT, "Intervention description and resolution reason are required");
        }

        var administrator = administrators.currentId();
        UUID author = administrator.orElseGet(() -> officers.currentActiveId()
                .filter(officers::lockAndIsActive)
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active field officer required")));

        Incident incident = incidents.lock(incidentId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
        if (administrator.isEmpty() && !author.equals(incident.responsibleOfficerId())) {
            throw new ApplicationException(FORBIDDEN, "Only the responsible officer can request resolution");
        }
        if (incident.status() != Incident.Status.IN_PROGRESS) {
            throw new ApplicationException(CONFLICT, "Incident must be in progress to request resolution");
        }
        if (incident.responsibleOfficerId() == null) {
            throw new ApplicationException(CONFLICT, "Assign a responsible officer before requesting resolution");
        }

        return requests.recordSubmission(ResolutionRequest.submit(incident.id(), author, description, reason, Instant.now()))
                .orElseThrow(() -> new ApplicationException(CONFLICT, "Incident already has a pending resolution request"));
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reject(UUID incidentId, UUID requestId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new ApplicationException(INVALID_INPUT, "Rejection reason is required");
        }
        UUID actorId = operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active central operator required"));
        Incident incident = incidents.lock(incidentId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
        if (incident.status() != Incident.Status.IN_PROGRESS) {
            throw new ApplicationException(CONFLICT, "Incident must be in progress to reject resolution");
        }
        if (!requests.rejectPending(incidentId, requestId, actorId, reason.strip())) {
            throw new ApplicationException(CONFLICT, "Resolution request must be pending for this incident");
        }
    }
}
