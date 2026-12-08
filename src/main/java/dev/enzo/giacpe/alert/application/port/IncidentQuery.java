package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Incident;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentQuery {

    List<Incident> list(Optional<UUID> officerScope);

    Optional<Incident> find(UUID incidentId, Optional<UUID> officerScope);
}
