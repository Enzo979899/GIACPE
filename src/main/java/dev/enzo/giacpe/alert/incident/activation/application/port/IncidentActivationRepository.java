package dev.enzo.giacpe.alert.incident.activation.application.port;

import dev.enzo.giacpe.alert.incident.application.port.IncidentLock;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;

import java.util.UUID;

public interface IncidentActivationRepository extends IncidentLock {

    Incident recordActivation(Incident incident, UUID actorId);
}
