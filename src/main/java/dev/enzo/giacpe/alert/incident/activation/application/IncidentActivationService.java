package dev.enzo.giacpe.alert.incident.activation.application;

import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.incident.activation.application.port.IncidentActivationRepository;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.CONFLICT;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.FORBIDDEN;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.NOT_FOUND;

@Service
@PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
public class IncidentActivationService {

    private final IncidentActivationRepository incidents;
    private final ActiveCentralOperatorLookup operators;

    public IncidentActivationService(IncidentActivationRepository incidents, ActiveCentralOperatorLookup operators) {
        this.incidents = incidents;
        this.operators = operators;
    }

    @Transactional
    public Incident activate(UUID incidentId) {
        UUID actorId = operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active central operator required"));
        Incident incident = incidents.lock(incidentId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
        if (!incident.canActivateIntervention()) {
            throw new ApplicationException(CONFLICT, "Incident status is " + incident.status());
        }
        return incidents.recordActivation(incident, actorId);
    }
}
