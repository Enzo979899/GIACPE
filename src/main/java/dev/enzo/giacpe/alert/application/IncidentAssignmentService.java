package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.application.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.application.port.IncidentAssignmentRepository;
import dev.enzo.giacpe.alert.application.port.ResolutionRequestRepository;
import dev.enzo.giacpe.alert.domain.model.Incident;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
@PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
public class IncidentAssignmentService {

    private final IncidentAssignmentRepository incidents;
    private final ActiveCentralOperatorLookup operators;
    private final FieldOfficerLookup officers;
    private final ResolutionRequestRepository requests;

    public IncidentAssignmentService(IncidentAssignmentRepository incidents, ActiveCentralOperatorLookup operators,
                                     FieldOfficerLookup officers, ResolutionRequestRepository requests) {
        this.incidents = incidents;
        this.operators = operators;
        this.officers = officers;
        this.requests = requests;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Incident assign(UUID incidentId, UUID officerId) {

        boolean eligible = officers.lockAndIsActive(officerId);
        UUID actorId = currentOperator();
        Incident incident = lockIncident(incidentId);
        if (!incident.canAssignOfficer()) {
            throw new ApplicationException(CONFLICT, "Incident must be active and have no responsible officer");
        }
        if (!eligible) {
            throw new ApplicationException(CONFLICT, "An active field officer is required");
        }
        return incidents.recordAssignment(incident, officerId, actorId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Incident reassign(UUID incidentId, UUID officerId) {
        boolean eligible = officers.lockAndIsActive(officerId);
        UUID actorId = currentOperator();
        Incident incident = lockIncident(incidentId);
        requireActiveAssignment(incident);
        if (officerId.equals(incident.responsibleOfficerId())) {
            throw new ApplicationException(CONFLICT, "Select a different responsible officer");
        }
        if (!eligible) {
            throw new ApplicationException(CONFLICT, "An active field officer is required");
        }
        requests.cancelPending(incidentId, actorId, "Responsible officer reassigned");
        return incidents.recordAssignment(incident, officerId, actorId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Incident remove(UUID incidentId) {
        UUID actorId = currentOperator();
        Incident incident = lockIncident(incidentId);
        requireActiveAssignment(incident);
        requests.cancelPending(incidentId, actorId, "Responsible officer removed");
        return incidents.recordAssignment(incident, null, actorId);
    }

    private UUID currentOperator() {
        return operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active central operator required"));
    }

    private Incident lockIncident(UUID incidentId) {
        return incidents.lock(incidentId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
    }

    private void requireActiveAssignment(Incident incident) {
        if (!incident.isActive() || incident.responsibleOfficerId() == null) {
            throw new ApplicationException(CONFLICT, "Incident must be active and have a responsible officer");
        }
    }
}
