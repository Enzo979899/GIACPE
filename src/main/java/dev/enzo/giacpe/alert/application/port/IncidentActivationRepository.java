package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Incident;

import java.util.Optional;
import java.util.UUID;

public interface IncidentActivationRepository {

    Optional<Incident> lock(UUID incidentId);

    Incident recordActivation(Incident incident, UUID actorId);
}
