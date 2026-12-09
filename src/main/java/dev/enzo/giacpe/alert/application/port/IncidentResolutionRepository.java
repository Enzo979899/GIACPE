package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Incident;

import java.util.UUID;

public interface IncidentResolutionRepository extends IncidentLock {

    boolean hasExceptionalClosurePermission(UUID actorId);

    void recordResolution(Incident incident, UUID actorId, UUID approvedRequestId, String exceptionalReason);
}
