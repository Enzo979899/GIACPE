package dev.enzo.giacpe.alert.incident.application;

import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.access.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.incident.application.port.AuthorizedIncidentAlertLookup;
import dev.enzo.giacpe.alert.incident.application.port.IncidentQuery;
import dev.enzo.giacpe.alert.incident.application.port.IncidentQuery.View;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.FORBIDDEN;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.NOT_FOUND;

@Service
@PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER', 'FIELD_OFFICER')")
@Transactional(readOnly = true)
public class IncidentQueryService implements AuthorizedIncidentAlertLookup {

    private final IncidentQuery incidents;
    private final ActiveCentralOperatorLookup operators;
    private final FieldOfficerLookup officers;

    public IncidentQueryService(IncidentQuery incidents, ActiveCentralOperatorLookup operators,
                                FieldOfficerLookup officers) {
        this.incidents = incidents;
        this.operators = operators;
        this.officers = officers;
    }

    public List<View> list(boolean archived) {
        return incidents.list(officerScope(), archived);
    }

    public View detail(UUID incidentId) {
        return incidents.find(incidentId, officerScope())
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
    }

    @Override
    public UUID alertIdForIncident(UUID incidentId) {
        return detail(incidentId).incident().alertId();
    }

    private Optional<UUID> officerScope() {
        if (operators.currentId().isPresent()) {
            return Optional.empty();
        }
        return Optional.of(officers.currentActiveId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active incident viewer required")));
    }
}
