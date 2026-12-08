package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.application.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.application.port.IncidentAssignmentRepository;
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

    public IncidentAssignmentService(IncidentAssignmentRepository incidents, ActiveCentralOperatorLookup operators,
                                     FieldOfficerLookup officers) {
        this.incidents = incidents;
        this.operators = operators;
        this.officers = officers;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Incident assign(UUID incidentId, UUID officerId) {

        boolean eligible = officers.lockAndIsActive(officerId);
        UUID actorId = operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active central operator required"));
        Incident incident = incidents.lock(incidentId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
        if (!incident.canAssignOfficer()) {
            throw new ApplicationException(CONFLICT, "Incident must be active and have no responsible officer");
        }
        if (!eligible) {
            throw new ApplicationException(CONFLICT, "An active field officer is required");
        }
        return incidents.recordAssignment(incidentId, officerId, actorId);
    }
}
