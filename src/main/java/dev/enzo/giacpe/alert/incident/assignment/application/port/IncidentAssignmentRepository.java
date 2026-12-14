package dev.enzo.giacpe.alert.incident.assignment.application.port;

import dev.enzo.giacpe.alert.incident.application.port.IncidentLock;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;

import java.util.List;
import java.util.UUID;

public interface IncidentAssignmentRepository extends IncidentLock {

    List<Incident> lockActiveAssignments(UUID officerId);

    Incident recordAssignment(Incident incident, UUID officerId, UUID actorId);
}
