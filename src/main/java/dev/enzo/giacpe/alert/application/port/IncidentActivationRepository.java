package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Incident;

import java.util.UUID;

public interface IncidentActivationRepository extends IncidentLock {

    Incident recordActivation(Incident incident, UUID actorId);
}
