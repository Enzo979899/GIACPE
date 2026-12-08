package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Incident;

import java.util.Optional;
import java.util.UUID;

public interface IncidentLock {

    Optional<Incident> lock(UUID incidentId);
}
