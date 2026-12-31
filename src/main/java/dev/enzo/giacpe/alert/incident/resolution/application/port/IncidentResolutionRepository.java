package dev.enzo.giacpe.alert.incident.resolution.application.port;

import dev.enzo.giacpe.alert.incident.application.port.IncidentLock;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;

import java.util.UUID;

public interface IncidentResolutionRepository extends IncidentLock {

    boolean hasExceptionalClosurePermission(UUID actorId);

    void recordResolution(Incident incident, UUID actorId, UUID approvedRequestId, String exceptionalReason);
}
