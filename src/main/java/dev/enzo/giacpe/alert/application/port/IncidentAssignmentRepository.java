package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Incident;

import java.util.UUID;

public interface IncidentAssignmentRepository extends IncidentLock {

    Incident recordAssignment(Incident incident, UUID officerId, UUID actorId);
}
