package dev.enzo.giacpe.alert.incident.application.port;

import java.util.UUID;

public interface AuthorizedIncidentAlertLookup {

    UUID alertIdForIncident(UUID incidentId);
}
