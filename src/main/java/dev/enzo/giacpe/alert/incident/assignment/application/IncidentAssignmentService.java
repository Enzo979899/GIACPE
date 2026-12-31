package dev.enzo.giacpe.alert.incident.assignment.application;

import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.access.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.incident.assignment.application.port.IncidentAssignmentRepository;
import dev.enzo.giacpe.alert.incident.resolution.application.port.ResolutionRequestRepository;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.notification.application.NotificationEvent;
import dev.enzo.giacpe.notification.application.NotificationEvent.Reference;
import dev.enzo.giacpe.notification.application.NotificationEvent.Type;
import org.springframework.context.ApplicationEventPublisher;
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
    private final ApplicationEventPublisher publisher;

    public IncidentAssignmentService(IncidentAssignmentRepository incidents, ActiveCentralOperatorLookup operators,
                                     FieldOfficerLookup officers, ResolutionRequestRepository requests,
                                     ApplicationEventPublisher publisher) {
        this.incidents = incidents;
        this.operators = operators;
        this.officers = officers;
        this.requests = requests;
        this.publisher = publisher;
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
        Incident assigned = incidents.recordAssignment(incident, officerId, actorId);
        notifyOfficer(Type.INCIDENT_OFFICER_ASSIGNED, "You were assigned as the responsible officer", incident, officerId);
        return assigned;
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
        Incident assigned = incidents.recordAssignment(incident, officerId, actorId);
        notifyOfficer(Type.INCIDENT_OFFICER_REASSIGNED, "You are no longer the responsible officer",
                incident, incident.responsibleOfficerId());
        notifyOfficer(Type.INCIDENT_OFFICER_REASSIGNED, "You are now the responsible officer", incident, officerId);
        return assigned;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Incident remove(UUID incidentId) {
        UUID actorId = currentOperator();
        Incident incident = lockIncident(incidentId);
        requireActiveAssignment(incident);
        requests.cancelPending(incidentId, actorId, "Responsible officer removed");
        Incident unassigned = incidents.recordAssignment(incident, null, actorId);
        notifyOfficer(Type.INCIDENT_OFFICER_REMOVED, "You were removed as the responsible officer",
                incident, incident.responsibleOfficerId());
        return unassigned;
    }

    private void notifyOfficer(Type type, String description, Incident incident, UUID officerId) {
        publisher.publishEvent(NotificationEvent.individual(type, description, Reference.INCIDENT, incident.id(), officerId));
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
